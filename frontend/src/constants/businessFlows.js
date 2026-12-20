/**
 * 业务流程展示页的数据源。
 *
 * 这里只维护“教学视图”中的流程目录、时序步骤和状态说明，不替代后端的
 * MessageCatalogService、MessageHandlerRegistry 或实时报文/票据数据。
 * 新增常用流程时，优先补充本文件中的目录项和步骤，不要在页面组件里硬编码业务文案。
 *
 * 【强制开发约束 · MCP 同步】
 * 凡在本文件新增、修改或删除任何业务流程及逐跳报文步骤，必须在同一次改动中同步更新 MCP 知识库：
 *   1. 在 `frontend/` 目录执行 `npm run sync:flow-atlas`（`npm run build` / `pnpm build` 也会自动执行），
 *      重新生成 `src/main/resources/cpes-flows/business-flows-atlas.json`；
 *   2. 后端 `CpesRulesKnowledgeService` 会直接加载该 JSON 供 MCP `cpes_smart_knowledge` /
 *      `cpes_query_rules_and_flows` 返回逐跳全链路流程；
 *   3. `AiPlatformIntegrationTest#businessFlowsAtlasMatchesFrontendSourceOfTruth` 会在 `mvn test`
 *      期间强制校验前后端流程 ID 与步骤一致性，严禁只改前端不同步 MCP。
 */

const FLOW_NOTE =
  "本页为业务学习视图，内容依据当前模拟器实现和 CPES 接口规范整理；真实报文、票据和状态以报文查询、票据查询页面为准。";

/**
 * 业务流程分类。
 *
 * 页面按报文族把流程目录拆成五个分类 tab，避免 35 条流程一次性占满页面。
 * `key` 与流程 id 的报文族前缀一致（CCM/PKM/NES/MEM/PAM）。
 */
export const FLOW_CATEGORIES = [
  {
    key: "CCM",
    label: "CCM 公共控制分册",
    shortLabel: "公共控制分册",
    description:
      "《公共控制分册》：营业日调整、基础数据、渠道会话、自由格式信息、数字证书和故障通知",
  },
  {
    key: "PKM",
    label: "PKM 安全控制分册",
    shortLabel: "安全控制分册",
    description: "《安全控制分册》：系统加密公钥交付、渠道加密公钥登记与系统密钥更新广播",
  },
  {
    key: "NES",
    label: "NES 非交易分册",
    shortLabel: "非交易分册",
    description:
      "《非交易分册》：出票、承兑、收票、保证、背书、贴现、质押、提示付款和撤票等非交易票据业务",
  },
  {
    key: "MEM",
    label: "MEM 业务主体分册",
    shortLabel: "业务主体分册",
    description:
      "《业务主体分册》：业务办理渠道、机构参与者、交易员、新原关系、创建修改通知和企业参与者主数据维护与通知",
  },
  {
    key: "PAM",
    label: "PAM 主动管理",
    shortLabel: "主动管理",
    description:
      "《业务主体分册》主动管理章节：企业主办/普通主动管理账户开通变更、信息维护、权限维护和通知",
  },
];

/**
 * 返回流程所属分类。
 *
 * 实现要点：流程 id 统一以报文族前缀开头（如 `CCM.013-DOWN`、`NES.011-AUTO`），
 * 直接取第一段作为分类键，避免在每条流程里重复维护 category 字段。
 *
 * @param {object} flow 业务流程定义。
 *
 * @returns {string} 分类键；未知流程返回空串。
 */
export function flowCategoryKey(flow) {
  return String(flow?.id ?? "").split(".")[0];
}


const PACKAGE_SEGMENTS = [
  {
    key: "type",
    label: "种类标识",
    length: 1,
    value: "5",
    hint: "AC01→5；AC02→6",
  },
  {
    key: "bank",
    label: "支付系统行号",
    length: 12,
    value: "100000000001",
    hint: "出票人开户行",
  },
  {
    key: "date",
    label: "登记日期",
    length: 8,
    value: "20261113",
    hint: "yyyyMMdd",
  },
  {
    key: "sequence",
    label: "当天流水",
    length: 8,
    value: "00000001",
    hint: "当日从 1 递增",
  },
  {
    key: "check",
    label: "校验码",
    length: 1,
    value: "0",
    hint: "仿真固定值",
  },
];

const SUBRANGE_RULE = {
  formula: "子票区间截止序号 = CdAmt ÷ 0.01",
  example: "1000.00 ÷ 0.01 = 100000",
  result: "000000000001,000000100000",
  note: "CdSplit=0 时子票区间固定为 0；每增加 1 个序号代表 0.01 元。",
};

const RECEIPT_FIELDS = [
  ["报文编号", "CIM.001.002"],
  ["方向", "下行 · 票交所 → 票据系统"],
  ["处理码", "R0I000000"],
  ["说明", "原业务申请已受理"],
  ["关联", "原业务申请报文"],
  ["业务含义", "仅受理，不代表最终业务成功"],
];

const FORWARD_FIELDS = [
  ["报文编号", "CIM.003.002"],
  ["方向", "下行 · 票交所 → 报文接收方"],
  ["报文用途", "业务转发"],
  ["转发内容", "原业务申请正文"],
  ["目标机构", "票据主档中的对手方渠道"],
  ["发送状态", "外部渠道待发送；内部虚拟机构已处理"],
];

const DETAIL_FIELDS = [
  ["报文编号", "CIM.025.001"],
  ["方向", "下行 · 票交所 → 报文接收方"],
  ["报文用途", "票据详细信息"],
  ["票据状态", "来自票据主档"],
  ["流通标志", "来自票据主档"],
  ["当前持票人", "来自票据主档"],
];

const RESPONSE_FIELDS = [
  ["报文编号", "CIM.004.002"],
  ["方向", "上行 · 报文接收方 → 票交所"],
  ["应答结果", "SU00 同意 / SU01 拒绝"],
  ["应答方", "票据主档中的对手方"],
  ["关联报文", "CIM.003.002"],
  ["处理方式", "虚拟机构自动应答；外部渠道等待真实回传"],
];

const RESPONSE_ACK_FIELDS = [
  ["报文编号", "CIM.001.002"],
  ["方向", "下行 · 票交所 → 报文接收方"],
  ["处理码", "R0I000000"],
  ["说明", "应答报文已接收"],
  ["关联报文", "CIM.004.002"],
  ["业务含义", "确认收到应答，不改变票据状态"],
];

const FINAL_FIELDS = [
  ["报文编号", "CIM.004.002"],
  ["方向", "下行 · 票交所 → 票据系统"],
  ["最终结果", "SU00 成功 / SU01 拒绝"],
  ["票据状态", "按业务结果更新"],
  ["状态事件", "按业务结果写入"],
  ["业务案例", "COMPLETED / REJECTED"],
];

const SETTLEMENT_FIELDS = [
  ["报文编号", "CAS.001.002"],
  ["方向", "下行 · 票交所 → 收款方"],
  ["清算结果", "R20 成功 / R21 失败"],
  ["清算流水号", "本次 DVP 清算流水"],
  ["结算金额", "票据包金额"],
  ["业务含义", "资金清算结果，不改变票据到期日"],
];

const pad = (value) => String(value).padStart(2, "0");

function initiatorParty(name, sub, tag) {
  return {
    key: "initiator",
    tone: "initiator",
    glyph: "发",
    role: "报文发起方",
    name,
    sub,
    tag,
    shortName: "票据系统",
  };
}

function receiverParty(name, sub, tag, shortName) {
  return {
    key: "receiver",
    tone: "receiver",
    glyph: "收",
    role: "报文接收方",
    name,
    sub,
    tag,
    shortName,
  };
}

const SIMULATOR_PARTY = {
  key: "simulator",
  tone: "simulator",
  glyph: "票",
  role: "票据模拟器",
  name: "CPES 票交所仿真",
  sub: "登记 · 校验 · 状态机 · 回执",
  tag: "模拟票交所",
  shortName: "票据模拟器",
};

function msgStep({
  id,
  tone,
  direction,
  from,
  to,
  messageCode,
  messageName,
  messageNumber,
  total,
  badge,
  title,
  summary,
  bullets = [],
  fields = [],
}) {
  return {
    id,
    kind: "message",
    tone,
    direction,
    from,
    to,
    messageCode,
    messageName,
    badge: badge ?? `报文 ${pad(messageNumber)} / ${pad(total)}`,
    title,
    summary,
    bullets,
    fields,
  };
}

function internalStep({
  id,
  title,
  summary,
  bullets = [],
  fields = [],
  chips = [],
}) {
  return {
    id,
    kind: "internal",
    tone: "internal",
    direction: "内部",
    from: "simulator",
    to: "simulator",
    badge: "模拟器内部处理",
    title,
    summary,
    bullets,
    fields,
    internalChips: chips,
  };
}

function requestStep({
  id,
  total,
  code,
  name,
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "up",
    direction: "上行",
    from: "initiator",
    to: "simulator",
    messageCode: code,
    messageName: name,
    messageNumber: 1,
    total,
    title,
    summary,
    bullets,
    fields,
  });
}

function receiptStep({ id, total, messageNumber = 2, title, summary, bullets, fields }) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "initiator",
    messageCode: "CIM.001.002",
    messageName: "通用业务确认",
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? RECEIPT_FIELDS,
  });
}

function forwardStep({
  id,
  total,
  messageNumber = 3,
  messageName = "通用业务转发",
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "receiver",
    messageCode: "CIM.003.002",
    messageName,
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? FORWARD_FIELDS,
  });
}

function detailStep({ id, total, title, summary, bullets, fields }) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "receiver",
    messageCode: "CIM.025.001",
    messageName: "票据详细信息下发",
    messageNumber: 4,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? DETAIL_FIELDS,
  });
}

function receiverResponseStep({
  id,
  total,
  messageNumber = 5,
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "up",
    direction: "上行",
    from: "receiver",
    to: "simulator",
    messageCode: "CIM.004.002",
    messageName: "通用业务应答",
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? RESPONSE_FIELDS,
  });
}

function receiverAckStep({
  id,
  total,
  messageNumber = 6,
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "receiver",
    messageCode: "CIM.001.002",
    messageName: "通用业务确认",
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? RESPONSE_ACK_FIELDS,
  });
}

function finalResultStep({
  id,
  total,
  messageNumber = 7,
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "initiator",
    messageCode: "CIM.004.002",
    messageName: "通用业务应答",
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? FINAL_FIELDS,
  });
}

function settlementStep({
  id,
  total,
  messageNumber,
  to,
  title,
  summary,
  bullets,
  fields,
}) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to,
    messageCode: "CAS.001.002",
    messageName: "通用结算结果",
    messageNumber,
    total,
    title,
    summary,
    bullets,
    fields: fields ?? SETTLEMENT_FIELDS,
  });
}

function ccm001Flow() {
  return {
    id: "CCM.001",
    code: "CCM.001.002",
    shortCode: "CCM001",
    label: "营业日调整通知",
    status: "available",
    stateTitle: "通知与路由状态",
    stateDescription:
      "按业务顺序展示 CCM001 生成、留痕和内部/外部路由结果。",
    level: "公共控制",
    summary:
      "票交所通过公共控制台向目标渠道下发营业日调整通知，批量告知营业日期和节假日标识。报文由票交所主动生成，目标渠道只接收，不需要业务应答；内部虚拟渠道本机留痕，外部渠道进入真实下行队列。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "条报文留痕",
    caseLabel: "无业务案例 · 按报文和下行任务留痕",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "控",
        role: "公共控制操作台",
        name: "票交所仿真 · 公共控制台",
        sub: "管理员选择目标渠道并填写营业日",
        tag: "生成 CCM.001.002",
        shortName: "公共控制台",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "收",
        role: "目标渠道",
        name: "机构渠道 / 外部票据系统",
        sub: "内部虚拟渠道或外部真实渠道",
        tag: "接收营业日通知",
        shortName: "目标渠道",
      },
    ],
    steps: [
      msgStep({
        id: "ccm001-send",
        tone: "down",
        direction: "下行",
        from: "initiator",
        to: "receiver",
        messageCode: "CCM.001.002",
        messageName: "营业日调整通知",
        messageNumber: 1,
        total: 1,
        title: "下发营业日调整通知",
        summary:
          "公共控制台按管理员填写的营业日期和节假日标识生成 CCM001，报文头发送方为票交所、接收方为目标渠道。",
        bullets: [
          "业务字段按 down XSD 写入一个或多个 DtInf，每个 DtInf 包含 Dt 和 HldyMk。",
          "首行日期默认当天，添加日期时自动在上一条基础上 +1 天；节假日标识 0 否、1 是。",
          "目标渠道为内部虚拟渠道时只保存报文并标记 COMPLETED/NOT_REQUIRED，不创建 HTTP 下行任务。",
          "目标渠道为机构 A 或其他外部渠道时登记 PENDING Outbox，由异步下行页查看真实发送结果。",
        ],
        fields: [
          ["报文编号", "CCM.001.002"],
          ["方向", "下行 · 票交所 → 目标渠道"],
          ["业务字段", "DtInf / Dt / HldyMk"],
          ["日期规则", "首行默认当天，逐行 +1 天"],
          ["节假日标识", "0 否 / 1 是"],
          ["路由方式", "内部本机处理 / 外部真实下行"],
          ["业务应答", "无；通知类报文不要求回执"],
          ["留痕重点", "原始 XML、191 字节报文头、发送状态"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "通知前",
        status: "未生成",
        circulation: null,
        event: "—",
        message: "—",
        note: "尚未提交营业日调整，不存在 CCM001 报文。",
      },
      {
        key: "generated",
        tone: "current",
        role: "报文生成",
        status: "已留痕",
        circulation: null,
        event: "MESSAGE_RECORDED",
        message: "CCM.001.002",
        connector: "生成",
        note: "报文头和原始 XML 已保存，处理状态为 COMPLETED。",
      },
      {
        key: "routed",
        tone: "current",
        role: "路由完成",
        status: "内部已处理 / 外部待发送",
        circulation: null,
        event: "COMPLETED / GENERATED",
        message: "CCM.001.002",
        connector: "路由",
        note: "内部渠道不写 Outbox；外部渠道登记真实下行任务。",
      },
    ],
    stateNote:
      "CCM001 是通知类下行报文，不改变票据状态，也不产生业务案例。观察重点是报文是否生成、目标渠道是否内部，以及外部渠道是否进入 Outbox。",
    rules: {
      description: "营业日调整通知的字段、日期和内部/外部下行路由规则。",
      failure: {
        title: "失败分支",
        small: "不生成报文",
        chain: [
          "目标渠道为空或已停用",
          "日期或节假日标识非法",
          "外部渠道未配置下行地址",
          "接口返回错误，不创建 Outbox",
        ],
        examples:
          "常见原因：目标渠道不存在、日期格式不是 yyyy-MM-dd、节假日标识不是 0/1、外部目标缺少 TICKET_SYSTEM_DOWNLINK_URL。",
      },
      boundary: {
        title: "触达边界",
        text: "只触达目标渠道：内部虚拟渠道本机留痕，机构 A 和其他外部渠道通过统一回调地址真实下发。票交所不等待目标渠道业务应答，也不改变任何票据主档。",
        next: "后续：在异步下行页查看外部渠道发送结果",
      },
    },
    note: FLOW_NOTE,
  };
}

function ccm002Flow() {
  return {
    id: "CCM.002",
    code: "CCM.002.002",
    shortCode: "CCM002",
    label: "基础数据变更通知",
    status: "available",
    stateTitle: "通知与路由状态",
    stateDescription:
      "按业务顺序展示 CCM002 数据项组装、留痕和内部/外部路由结果。",
    level: "公共控制",
    summary:
      "票交所通过公共控制台向目标渠道下发基础数据变更通知，一次可携带多个公共数据项。每个数据项包含变更类型、生效类型、生效日期、数据类别、数据代码、数据类型和数据值，字段和代码来自《附录2 基础数据清单》。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "条报文留痕",
    caseLabel: "无业务案例 · 按报文和下行任务留痕",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "控",
        role: "公共控制操作台",
        name: "票交所仿真 · 公共控制台",
        sub: "管理员选择目标渠道并填写公共数据",
        tag: "生成 CCM.002.002",
        shortName: "公共控制台",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "收",
        role: "目标渠道",
        name: "机构渠道 / 外部票据系统",
        sub: "内部虚拟渠道或外部真实渠道",
        tag: "接收基础数据变更",
        shortName: "目标渠道",
      },
    ],
    steps: [
      msgStep({
        id: "ccm002-send",
        tone: "down",
        direction: "下行",
        from: "initiator",
        to: "receiver",
        messageCode: "CCM.002.002",
        messageName: "基础数据变更通知",
        messageNumber: 1,
        total: 1,
        title: "下发基础数据变更通知",
        summary:
          "公共控制台按管理员填写的数据项生成 CCM002，每个 CmonDt 对应一个基础数据变更，报文头发送方为票交所、接收方为目标渠道。",
        bullets: [
          "CmonDt 按 AltrnTp、FctvTp、FctvDt、CmonDtClss、CmonDtCd、CmonDtTp、CmonDtVal 顺序输出。",
          "数据类别和数据代码来自《附录2 基础数据清单》下拉，数据类型只读，数据值默认示例值。",
          "CCM.002 XSD 只支持 CT00—CT04，页面目录已过滤其他附录类型。",
          "内部虚拟渠道只保存报文并标记 COMPLETED/NOT_REQUIRED；外部渠道登记 PENDING Outbox。",
        ],
        fields: [
          ["报文编号", "CCM.002.002"],
          ["方向", "下行 · 票交所 → 目标渠道"],
          ["业务字段", "CmonDt 数据项列表"],
          ["变更类型", "CC00 / CC01 / CC02"],
          ["生效类型", "FT00 立即 / FT01 指定日期"],
          ["数据类型", "CT00—CT04"],
          ["数据来源", "附录2 公共数据类别、代码和示例值"],
          ["路由方式", "内部本机处理 / 外部真实下行"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "通知前",
        status: "未生成",
        circulation: null,
        event: "—",
        message: "—",
        note: "尚未提交基础数据变更，不存在 CCM002 报文。",
      },
      {
        key: "generated",
        tone: "current",
        role: "报文生成",
        status: "已留痕",
        circulation: null,
        event: "MESSAGE_RECORDED",
        message: "CCM.002.002",
        connector: "生成",
        note: "数据项已按 XSD 顺序组装并保存原始 XML。",
      },
      {
        key: "routed",
        tone: "current",
        role: "路由完成",
        status: "内部已处理 / 外部待发送",
        circulation: null,
        event: "COMPLETED / GENERATED",
        message: "CCM.002.002",
        connector: "路由",
        note: "内部渠道不写 Outbox；外部渠道登记真实下行任务。",
      },
    ],
    stateNote:
      "CCM002 是通知类下行报文，不改变票据状态，也不产生业务案例。页面的关键约束是数据项来自附录2、数据类型只支持 CT00—CT04，以及目标渠道的内外部路由。",
    rules: {
      description: "基础数据变更通知的数据项、代码约束和内部/外部下行路由规则。",
      failure: {
        title: "失败分支",
        small: "不生成报文",
        chain: [
          "数据项为空或超过 100 条",
          "类别/代码/类型不在目录内",
          "生效日期或数据值非法",
          "外部渠道未配置下行地址",
        ],
        examples:
          "常见原因：数据类别与数据代码不匹配、数据类型不在 CT00—CT04、指定生效日期缺失、数据值为空或超长、外部目标缺少回调地址。",
      },
      boundary: {
        title: "触达边界",
        text: "只触达目标渠道：内部虚拟渠道只留报文，机构 A 和其他外部渠道通过统一回调地址真实下发。通知不等待业务应答，也不修改本机公共数据主表。",
        next: "后续：在异步下行页查看外部渠道发送结果",
      },
    },
    note: FLOW_NOTE,
  };
}

function ccm008Flow() {
  return {
    id: "CCM.008",
    code: "CCM.008.002",
    shortCode: "CCM008",
    label: "自由格式信息",
    status: "available",
    level: "公共控制",
    summary:
      "发起渠道向票交所提交自由格式信息，票交所校验发起方、接收方、正文、附件和扩展属性后，向发起渠道返回 CIM001 受理确认；接收方为其他渠道时转发 CCM008，接收方为票交所时只确认不转发。参与者只能点对点发送，广播只能由票交所发起。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "个自由格式会话",
    caseLabel: "无业务案例 · 按报文对话链留痕",
    stateTitle: "自由格式信息状态",
    stateDescription:
      "按业务顺序展示自由格式信息受理、转发或仅确认的会话状态。",
    parties: [
      initiatorParty(
        "票据系统 · 发起渠道",
        "机构渠道 / 自由格式发起方",
        "发起 CCM.008.002",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "接收渠道 · 报文中转对象",
        "机构渠道 / 自由格式接收方",
        "接收 CCM008 转发",
        "接收渠道",
      ),
    ],
    steps: [
      requestStep({
        id: "ccm008-request",
        total: 3,
        code: "CCM.008.002",
        name: "自由格式信息",
        title: "提交自由格式信息",
        summary:
          "发起渠道组装 CCM008，Sndr 填自己的渠道和可选参与者，Rcvr 填点对点接收方或票交所，MsgCnts 填正文、可选附件和扩展名。",
        bullets: [
          "Sndr/MbrId 必须为 6 位数字、与报文头发送渠道一致且不能是票交所；Sndr/BrId 可缺省，单个 0 为供应链平台/B2B 平台标识。",
          "参与者只能点对点发送，Rcvr/MbrId=999999 的广播请求会被拒绝；接收方为票交所时填 000000/000000000。",
          "正文 Cnts 为 1—1000 字；附件 Att 为 Base64，上行最长 2,000,000 字符。",
          "有附件时 FileSuffix 必填，且只允许公共控制分册规定的图片、Office、PDF 和压缩包扩展名。",
          "CCM008 上行 XSD 没有签名节点，不生成 PtcptSgntr。",
        ],
        fields: [
          ["报文编号", "CCM.008.002"],
          ["方向", "上行 · 发起渠道 → 票交所"],
          ["发起方", "Sndr / 6 位渠道 + 可选 1—9 位参与者"],
          ["接收方", "Rcvr / 6 位渠道 + 可选 1—9 位参与者"],
          ["正文", "MsgCnts/Cnts，1—1000 字"],
          ["附件", "MsgCnts/Att，Base64；FileSuffix 有附件时必填"],
          ["扩展信息", "ExtInfs/ExtInf，Name 1—150 字，Value 非空"],
          ["签名", "无"],
        ],
      }),
      internalStep({
        id: "ccm008-route",
        title: "校验地址、正文、附件并决定路由",
        summary:
          "票交所校验发起方与报文头一致、接收方不是广播且为有效参与者、正文和附件合法，再生成 CIM001，并按接收方决定是否转发 CCM008。",
        chips: ["身份校验", "点对点校验", "正文/附件", "CIM001", "转发 CCM008"],
        bullets: [
          "发起方、接收方渠道与机构参与者必须成对匹配；接收渠道处于 FA00 故障状态时拒绝。",
          "参与者上行广播 999999 返回 BROADCAST_NOT_ALLOWED；接收方为票交所 000000 时只生成确认，不生成转发报文。",
          "正文去空白后非空；附件先校验上行长度，再去除空白并按标准 Base64 解码；扩展名按白名单和附件必填规则校验。",
          "业务校验失败同样生成失败 CIM001，原上行报文标记 REJECTED 并保留稳定错误码，不生成转发报文。",
          "接收方为其他渠道时转发 CCM008，业务字段保留原 Sndr、Rcvr、MsgCnts 和 ExtInfs。",
        ],
        fields: [
          ["发起方校验", "Sndr/MbrId 与报文头一致且不是票交所"],
          ["接收方校验", "6 位渠道；参与者与渠道成对；FA00 拒绝"],
          ["广播校验", "参与者上行 Rcvr/MbrId=999999 → BROADCAST_NOT_ALLOWED"],
          ["正文校验", "Cnts 去空白后 1—1000 字"],
          ["附件校验", "上行 Base64 ≤ 2,000,000 字符；扩展名白名单"],
          ["确认报文", "CIM.001.002 → 发起渠道"],
          ["转发报文", "CCM.008.002 → 接收渠道（接收方不是票交所时）"],
        ],
      }),
      msgStep({
        id: "ccm008-forward",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.008.002",
        messageName: "自由格式信息",
        messageNumber: 2,
        total: 3,
        title: "向接收渠道转发自由格式信息",
        summary:
          "票交所把自由格式信息转发给接收渠道，业务字段保持原值；接收方为票交所时不生成这一步。",
        bullets: [
          "转发报文保留原 Sndr、Rcvr、MsgCnts/Cnts、Att、FileSuffix 和 ExtInfs。",
          "报文头 SenderID=000000、ReceiverID=接收渠道、OrigSender=发起渠道、OrigReceiver=接收渠道。",
          "CCM008 下行 XSD 没有签名节点，不生成 CdesSgntr。",
          "内部虚拟渠道只落库并标记 COMPLETED/NOT_REQUIRED；外部渠道登记真实 Outbox，发送状态为 PENDING。",
        ],
        fields: [
          ["报文编号", "CCM.008.002"],
          ["方向", "下行 · 票交所 → 接收渠道"],
          ["发起方", "原 Sndr，不改变"],
          ["接收方", "原 Rcvr，不改变"],
          ["正文/附件", "原 MsgCnts，不改变"],
          ["转发头", "OrigSender=发起渠道，OrigReceiver=接收渠道"],
          ["发送状态", "内部 NOT_REQUIRED / 外部 PENDING"],
        ],
      }),
      receiptStep({
        id: "ccm008-receipt",
        total: 3,
        messageNumber: 3,
        title: "向发起渠道返回受理确认",
        summary:
          "票交所向发起渠道返回 CIM001，确认自由格式信息已受理；确认不代表接收渠道已阅读或已处理。",
        bullets: [
          "成功时处理码 R0I000000，说明为“自由格式信息已受理”。",
          "确认报文关联原 CCM008 的 MsgId，接收方为报文头发起渠道。",
          "业务校验失败时返回失败 CIM001，原上行报文标记 REJECTED。",
          "发起渠道为内部渠道时只落库，外部渠道登记 Outbox。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 发起渠道"],
          ["处理码", "成功 R0I000000 / 失败 R0O100001"],
          ["说明", "自由格式信息已受理，或失败原因和稳定错误码"],
          ["关联", "原 CCM.008.002"],
          ["业务含义", "仅受理，不代表接收渠道已处理"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "发起前",
        status: "未提交",
        circulation: null,
        event: "—",
        message: "—",
        note: "发起渠道尚未提交自由格式信息。",
      },
      {
        key: "accepted",
        tone: "current",
        role: "已受理",
        status: "已生成 CIM001",
        circulation: null,
        event: "CCM.008_RECEIVED",
        message: "CCM.008.002",
        connector: "受理",
        note: "发起渠道收到 CIM001；接收方为票交所时流程到此结束。",
      },
      {
        key: "forwarded",
        tone: "current",
        role: "点对点转发",
        status: "接收渠道已收到转发",
        circulation: null,
        event: "CCM.008_FORWARDED",
        message: "CCM.008.002",
        connector: "转发",
        note: "接收渠道为其他渠道时，票交所另行生成一条下行 CCM008；内部渠道只留痕，外部渠道进入 Outbox。",
      },
    ],
    stateNote:
      "CCM008 流程的观察重点是三份留痕：上行 CCM008、下行 CCM008（仅点对点）和 CIM001 受理确认。参与者只能点对点发送；接收方为票交所或广播场景不生成转发报文。",
    rules: {
      description: "自由格式信息的地址、正文、附件、确认和点对点转发规则。",
      failure: {
        title: "失败分支",
        small: "生成失败 CIM001",
        chain: [
          "发起方与报文头不一致或使用票交所身份",
          "接收方使用 999999 广播地址",
          "正文为空或超过 1000 字",
          "附件不是合法 Base64 或缺少合法扩展名",
          "接收渠道处于 FA00 故障状态",
        ],
        examples:
          "常见原因：Sndr/MbrId 与 SenderID 不一致、参与者代码与渠道不匹配、附件缺 FileSuffix、扩展名为 txt/exe 等非白名单值、接收渠道不存在或已停用、接收渠道已被 CCM014 标记故障。",
      },
      boundary: {
        title: "触达边界",
        text: "只触达发起渠道和接收渠道：CIM001 回到发起渠道，点对点场景下 CCM008 转发给接收渠道；接收方为票交所时只确认不转发。内部渠道只留痕，外部渠道登记真实 Outbox；票交所不解析附件业务内容，也不等待接收渠道业务应答。",
        next: "后续：在报文查询中按 CCM.008.002 查看上行、转发和 CIM001 留痕",
      },
    },
    note: FLOW_NOTE,
  };
}

function ccm009Flow() {
  return {
    id: "CCM.009",
    code: "CCM.009.002",
    shortCode: "CCM009",
    label: "业务查询",
    status: "available",
    level: "公共控制",
    summary:
      "查询方渠道向票交所提交业务查询书，票交所校验查询方、查复方和查询书后，向查询方返回 CIM001 受理确认，并向查复方转发 CCM009。查询书号由渠道按本渠道当日唯一编制，查询方和查复方身份在转发时保持不变。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "个查询会话",
    caseLabel: "无业务案例 · 按报文对话链留痕",
    stateTitle: "查询会话状态",
    stateDescription:
      "按业务顺序展示查询受理、转发和等待查复的会话状态。",
    parties: [
      initiatorParty(
        "票据系统 · 查询方渠道",
        "机构渠道 / 查询方",
        "发起 CCM.009.002",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "查复方 · 交易对手机构",
        "机构渠道 / 查复方",
        "接收查询转发",
        "查复方",
      ),
    ],
    steps: [
      requestStep({
        id: "ccm009-request",
        total: 3,
        code: "CCM.009.002",
        name: "业务查询书",
        title: "提交业务查询",
        summary:
          "查询方组装 CCM009，Qryr 填自己的渠道和机构参与者，Rspnr 填查复方，BizQryInf 填查询日期、8 位查询书号和查询内容。",
        bullets: [
          "Qryr.MbrId/Rspnr.MbrId 为 6 位业务办理渠道代码，Qryr.BrId/Rspnr.BrId 为 9 位机构参与者代码。",
          "QryId 为 8 位数字，按本渠道当日唯一编制；内容 1—1000 字。",
          "上行报文使用 PtcptSgntr 签名节点，通过 up/CCM.009.002 XSD 校验。",
          "报文头发送方必须是查询方，OrigSender=查询方、OrigReceiver=票交所。",
        ],
        fields: [
          ["报文编号", "CCM.009.002"],
          ["方向", "上行 · 查询方 → 票交所"],
          ["查询方", "Qryr / 6 位渠道 + 9 位机构"],
          ["查复方", "Rspnr / 6 位渠道 + 9 位机构"],
          ["查询书", "QryDt 查询日期 + QryId 8 位书号"],
          ["查询内容", "Cnts，1—1000 字"],
          ["签名", "PtcptSgntr"],
        ],
      }),
      internalStep({
        id: "ccm009-route",
        title: "校验查询并生成确认与转发",
        summary:
          "票交所校验发送方、查询方/查复方、书号和内容，向查询方生成 CIM001，并向查复方转发 CCM009。",
        chips: ["身份校验", "书号校验", "CIM001", "转发 CCM009"],
        bullets: [
          "报文头发送方必须与 Qryr 的 6 位渠道和 9 位机构参与者一致。",
          "查询方和查复方必须存在且状态有效；查询书号必须为 8 位数字。",
          "向查询方生成 CIM001 受理确认，说明为“业务查询已受理”。",
          "向查复方转发 CCM009，保留原 Qryr、Rspnr 和 BizQryInf。",
        ],
        fields: [
          ["查询方校验", "渠道与机构参与者成对匹配"],
          ["查询书校验", "QryId 8 位数字、内容 1—1000 字"],
          ["确认报文", "CIM.001.002 → 查询方"],
          ["转发报文", "CCM.009.002 → 查复方"],
          ["转发头", "OrigSender=查询方，OrigReceiver=查复方"],
          ["下行路由", "内部本机处理 / 外部真实下行"],
        ],
      }),
      msgStep({
        id: "ccm009-forward",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.009.002",
        messageName: "业务查询书",
        messageNumber: 2,
        total: 3,
        title: "向查复方转发查询",
        summary:
          "票交所把查询书转发给查复方，业务字段保持原值，报文头改为票交所发送、查复方接收。",
        bullets: [
          "转发报文保留 Qryr、Rspnr、QryDt、QryId 和查询内容。",
          "报文头 OrigSender 为查询方渠道，OrigReceiver 为查复方渠道。",
          "内部虚拟渠道只落库并标记 COMPLETED/NOT_REQUIRED。",
          "外部渠道登记真实 Outbox，发送状态为 PENDING。",
        ],
        fields: [
          ["报文编号", "CCM.009.002"],
          ["方向", "下行 · 票交所 → 查复方"],
          ["查询方", "原 Qryr，不改变"],
          ["查复方", "原 Rspnr，不改变"],
          ["查询书", "原 QryDt/QryId，不改变"],
          ["发送状态", "内部 NOT_REQUIRED / 外部 PENDING"],
        ],
      }),
      receiptStep({
        id: "ccm009-receipt",
        total: 3,
        messageNumber: 3,
        title: "向查询方返回受理确认",
        summary:
          "票交所向查询方返回 CIM001，确认查询已受理；确认不代表查复方已经查复。",
        bullets: [
          "处理码 R0I000000，说明为“业务查询已受理”。",
          "确认报文关联原 CCM009 的 MsgId。",
          "查询方为内部渠道时只落库，外部渠道登记 Outbox。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 查询方"],
          ["处理码", "R0I000000"],
          ["说明", "业务查询已受理"],
          ["关联", "原 CCM.009.002"],
          ["业务含义", "仅受理，不代表查复方已回复"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "查询前",
        status: "未发起",
        circulation: null,
        event: "—",
        message: "—",
        note: "查询方尚未提交业务查询。",
      },
      {
        key: "accepted",
        tone: "current",
        role: "查询已受理",
        status: "已生成确认与转发",
        circulation: null,
        event: "QUERY_ACCEPTED",
        message: "CCM.009.002",
        connector: "受理",
        note: "查询方收到 CIM001，查复方收到转发 CCM009。",
      },
      {
        key: "waiting",
        tone: "planned",
        role: "后续：业务查复",
        status: "等待查复方",
        circulation: null,
        event: "REPLY_PENDING",
        message: "CCM.010.002",
        connector: "后续",
        note: "查复方处理后通过 CCM010 回复，本流程不生成查复书。",
      },
    ],
    stateNote:
      "查询流程的观察重点是三份留痕：查询上行 CCM009、转发 CCM009 和查询方 CIM001。受理确认只代表票交所收到查询，不代表查复方已经处理；查复结果以 CCM010 为准。",
    rules: {
      description: "业务查询的身份、查询书、确认和转发规则。",
      failure: {
        title: "失败分支",
        small: "不生成确认和转发",
        chain: [
          "查询方或查复方无效",
          "发送方与 Qryr 不一致",
          "查询书号不是 8 位数字",
          "内容为空或超过 1000 字",
        ],
        examples:
          "常见原因：渠道与机构参与者不匹配、票交所被填成查询方/查复方、QryId 为空或长度不是 8、查询内容超长、外部查复方缺少下行地址。",
      },
      boundary: {
        title: "触达边界",
        text: "查询流程只触达查询方和查复方：CIM001 回到查询方，CCM009 转发给查复方。内部渠道只留痕，外部渠道登记真实 Outbox；票交所不代替查复方生成查复书。",
        next: "后续：查复方通过 CCM.010.002 业务查复回复",
      },
    },
    note: FLOW_NOTE,
  };
}

function ccm010Flow() {
  return {
    id: "CCM.010",
    code: "CCM.010.002",
    shortCode: "CCM010",
    label: "业务查复",
    status: "available",
    level: "公共控制",
    summary:
      "查复方渠道针对原查询书提交业务查复，票交所校验查复方、原查询标识和原查询书号后，向查复方返回 CIM001，并向查询方转发 CCM010。查复必须带回原查询日期和书号，不能借查复修改原查询归属。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "个查复会话",
    caseLabel: "无业务案例 · 按报文对话链留痕",
    stateTitle: "查复会话状态",
    stateDescription:
      "按业务顺序展示查复受理、转发和查询方收到查复的会话状态。",
    parties: [
      initiatorParty(
        "票据系统 · 查复方渠道",
        "机构渠道 / 查复方",
        "发起 CCM.010.002",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "查询方 · 原查询机构",
        "机构渠道 / 查询方",
        "接收查复转发",
        "查询方",
      ),
    ],
    steps: [
      requestStep({
        id: "ccm010-request",
        total: 3,
        code: "CCM.010.002",
        name: "业务查复书",
        title: "提交业务查复",
        summary:
          "查复方组装 CCM010，OrgnlMsgId 关联原查询报文，Qryr/Rspnr 和原查询书号保持与原查询一致，BizRspnInf 填写本次查复日期、8 位查复书号和内容。",
        bullets: [
          "OrgnlMsgId 必须指向原 CCM009 的业务报文标识号。",
          "Qryr、Rspnr、QryDt、QryId 必须与原查询完全一致。",
          "RspnId 为 8 位数字，按本渠道当日唯一编制；内容 1—1000 字。",
          "上行报文使用 PtcptSgntr 签名节点，通过 up/CCM.010.002 XSD 校验。",
        ],
        fields: [
          ["报文编号", "CCM.010.002"],
          ["方向", "上行 · 查复方 → 票交所"],
          ["原查询标识", "OrgnlMsgId / 原 CCM009 MsgId"],
          ["查询方/查复方", "Qryr/Rspnr，与原查询一致"],
          ["原查询书", "BizQryInf / QryDt + QryId"],
          ["查复书", "BizRspnInf / RspnDt + RspnId + Cnts"],
          ["签名", "PtcptSgntr"],
        ],
      }),
      internalStep({
        id: "ccm010-route",
        title: "校验原查询并生成确认与转发",
        summary:
          "票交所校验发送方与 Rspnr、原查询存在且为 CCM009、原查询方/查复方/日期/书号一致，再生成 CIM001 并转发 CCM010。",
        chips: ["原查询校验", "身份比对", "CIM001", "转发 CCM010"],
        bullets: [
          "报文头发送方必须与 Rspnr 的 6 位渠道和 9 位机构参与者一致。",
          "按 OrgnlMsgId 找到原 CCM009，且必须是已转发给查复方的下行查询。",
          "Qryr/Rspnr/QryDt/QryId 任一项不一致都拒绝，防止查复篡改原查询。",
          "向查复方生成 CIM001，向查询方转发 CCM010。",
        ],
        fields: [
          ["原查询校验", "存在、CCM009、下行转发"],
          ["原查询一致性", "Qryr/Rspnr/QryDt/QryId 全部一致"],
          ["查复书校验", "RspnId 8 位数字、内容 1—1000 字"],
          ["确认报文", "CIM.001.002 → 查复方"],
          ["转发报文", "CCM.010.002 → 查询方"],
          ["转发头", "OrigSender=查复方，OrigReceiver=查询方"],
        ],
      }),
      msgStep({
        id: "ccm010-forward",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.010.002",
        messageName: "业务查复书",
        messageNumber: 2,
        total: 3,
        title: "向查询方转发查复",
        summary:
          "票交所把查复书转发给原查询方，带回原查询日期、书号和本次查复内容。",
        bullets: [
          "OrgnlMsgId 指向原查询报文标识。",
          "BizQryInf 带回原 QryDt/QryId，BizRspnInf 携带本次 RspnDt/RspnId/Cnts。",
          "内部虚拟渠道只落库并标记 COMPLETED/NOT_REQUIRED。",
          "外部渠道登记真实 Outbox，发送状态为 PENDING。",
        ],
        fields: [
          ["报文编号", "CCM.010.002"],
          ["方向", "下行 · 票交所 → 查询方"],
          ["原查询标识", "OrgnlMsgId，指向原 CCM009"],
          ["原查询书", "QryDt/QryId，与原查询一致"],
          ["查复书", "RspnDt/RspnId/Cnts"],
          ["发送状态", "内部 NOT_REQUIRED / 外部 PENDING"],
        ],
      }),
      receiptStep({
        id: "ccm010-receipt",
        total: 3,
        messageNumber: 3,
        title: "向查复方返回受理确认",
        summary:
          "票交所向查复方返回 CIM001，确认查复已受理；确认不代表查询方已收到或已处理。",
        bullets: [
          "处理码 R0I000000，说明为“业务查复已受理”。",
          "确认报文关联原 CCM010 的 MsgId。",
          "查复方为内部渠道时只落库，外部渠道登记 Outbox。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 查复方"],
          ["处理码", "R0I000000"],
          ["说明", "业务查复已受理"],
          ["关联", "原 CCM.010.002"],
          ["业务含义", "仅受理，不代表查询方业务处理结果"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "查复前",
        status: "原查询待查复",
        circulation: null,
        event: "CCM.009_RECEIVED",
        message: "CCM.009.002",
        note: "查复方已收到转发的业务查询，尚未提交查复。",
      },
      {
        key: "accepted",
        tone: "current",
        role: "查复已受理",
        status: "已生成确认与转发",
        circulation: null,
        event: "REPLY_ACCEPTED",
        message: "CCM.010.002",
        connector: "受理",
        note: "查复方收到 CIM001，查询方收到转发 CCM010。",
      },
      {
        key: "closed",
        tone: "current",
        role: "查询方已收到查复",
        status: "查复链完成",
        circulation: null,
        event: "REPLY_FORWARDED",
        message: "CCM.010.002",
        connector: "转发",
        note: "查询方按原 OrgnlMsgId 关联回原查询，形成完整对话链。",
      },
    ],
    stateNote:
      "查复流程的观察重点是原查询关联：OrgnlMsgId、Qryr/Rspnr、QryDt/QryId 必须与原 CCM009 一致。转发 CCM010 到查询方、CIM001 到查复方，二者都按内部/外部渠道路由。",
    rules: {
      description: "业务查复的原查询关联、查复书和转发规则。",
      failure: {
        title: "失败分支",
        small: "不生成确认和转发",
        chain: [
          "原查询不存在或不是 CCM009",
          "查复方与原 Rspnr 不一致",
          "原查询日期/书号不一致",
          "查复书号或内容非法",
        ],
        examples:
          "常见原因：OrgnlMsgId 指向错误报文、原查询未转发给该查复方、QryId 被篡改、RspnId 不是 8 位、内容为空或超长。",
      },
      boundary: {
        title: "触达边界",
        text: "查复流程只触达查复方和原查询方：CIM001 回到查复方，CCM010 转发给查询方。内部渠道只留痕，外部渠道登记真实 Outbox；查复不能修改原查询报文和原查询书号。",
        next: "后续：查询方按 CCM010 完成业务处理",
      },
    },
    note: FLOW_NOTE,
  };
}

const CCM004_FIELDS = [
  ["报文编号", "CCM.004.002"],
  ["方向", "下行 · 票交所 → 目标渠道"],
  ["原系统日期", "OrgnlSysDt"],
  ["当前系统日期", "SysDt"],
  ["原系统状态", "OrgnlSysSts：SS00 营业 / SS01 日终"],
  ["当前系统状态", "CurSysSts：SS00 营业 / SS01 日终"],
  ["签名", "CdesSgntr，本期为 SIMULATED 占位"],
  ["业务应答", "无；通知类报文不要求回执"],
];

const CCM005_FIELDS = [
  ["报文编号", "CCM.005.002"],
  ["方向", "上行 · 渠道 → 票交所"],
  ["操作类型", "ActnTp/TpMk：TM00 登录 / TM01 退出"],
  ["渠道定位", "报文头 SenderID，6 位渠道代码"],
  ["签名", "PtcptSgntr，本期为结构占位、不验签"],
  ["业务应答", "CCM.006.002 下行"],
  ["幂等", "重复登录/退出按成功处理"],
  ["登录门禁", "默认开启；未登录业务报文被拒绝（可在参数配置页关闭）"],
];

const CCM006_FIELDS = [
  ["报文编号", "CCM.006.002"],
  ["方向", "下行 · 票交所 → 渠道"],
  ["关联报文", "OrgnlMsgId / 原 CCM.005.002"],
  ["处理结果", "BizCtrlInf/PrcCd、PrcMsg"],
  ["回显字段", "ActnTp/TpMk + SysStsInf/SysDt、CurSysSts"],
  ["签名", "无；down XSD 没有签名节点"],
  ["业务应答", "无二级确认"],
  ["路由", "内部渠道本机记录 / 外部渠道 Outbox"],
];

const CCM007_FIELDS = [
  ["报文编号", "CCM.007.002"],
  ["方向", "下行 · 票交所 → 目标渠道"],
  ["业务字段", "NtInf/Cnts，退出原因 1—150 字"],
  ["签名", "无；down XSD 没有签名节点"],
  ["发起入口", "公共控制页 CCM007 业务卡"],
  ["目标渠道", "单个目标渠道"],
  ["业务应答", "无"],
  ["会话更新", "同事务置 FORCED_OUT"],
];

const CCM014_FIELDS = [
  ["报文编号", "CCM.014.002"],
  ["方向", "下行 · 票交所 → 全市场（999999）"],
  ["状态类型", "StsInf/Tp：FA00 故障 / FA01 正常"],
  ["被通知渠道", "NdInf/MbrId，1—100 个 6 位渠道"],
  ["扩展信息", "ExtInfs 可选"],
  ["签名", "无；down XSD 没有签名节点"],
  ["业务应答", "无"],
  ["下行任务", "存在外部渠道时只登记一条广播 Outbox"],
];

const CCM013_DOWN_FIELDS = [
  ["报文编号", "CCM.013.002"],
  ["方向", "下行 · 票交所 → 单渠道或 999999 广播"],
  ["变更类型", "ChngTp：CC00 新增/更换、CC02 撤销"],
  ["签名", "CdesSgntr：PKCS#7 SignedData"],
  ["签名证书", "内嵌票交所当前自签名 SM2 证书"],
  ["签名范围", "<MainBody> 原始文本，SM3withSM2"],
  ["公钥位置", "随 PKCS#7 证书携带；XSD 无独立公钥字段"],
  ["业务应答", "无；渠道验签后更新本地信任"],
];

const CCM013_UP_FIELDS = [
  ["报文编号", "CCM.013.002"],
  ["方向", "上行 · 渠道 → 票交所"],
  ["变更类型", "ChngTp：CC00 新增/更换、CC02 撤销"],
  ["签名", "PtcptSgntr：PKCS#7 SignedData"],
  ["签名证书", "内嵌上报渠道当前自签名 SM2 证书"],
  ["签名范围", "<MainBody> 原始文本，SM3withSM2"],
  ["渠道定位", "报文头 SenderID，6 位渠道代码"],
  ["业务应答", "CIM.001.002 成功/失败确认"],
];

const CIM001_CERT_FIELDS = [
  ["报文编号", "CIM.001.002"],
  ["方向", "下行 · 票交所 → 上报渠道"],
  ["关联报文", "原 CCM.013.002"],
  ["处理码", "成功码 / 失败码"],
  ["处理说明", "证书绑定、撤销或失败原因"],
  ["签名", "无；CIM001 down XSD 没有签名节点"],
  ["失败语义", "原 CCM013 置 REJECTED，不写证书状态"],
  ["业务含义", "仅确认证书处理结果"],
];

function ccm004Flow() {
  return {
    id: "CCM.004",
    code: "CCM.004.002",
    shortCode: "CCM004",
    label: "系统状态变更通知",
    status: "available",
    level: "公共控制",
    summary:
      "票交所完成日终阶段切换或切日后，向每个目标渠道下发系统状态变更通知。完整日终会发送两次：开始日终时 SS00→SS01，切日时 SS01→SS00 并推进业务日期；每次按目标渠道各生成一条 CCM.004.002。报文只告知系统日期和状态，不要求渠道应答。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 2,
    stateChangeLabel: "次系统状态变更",
    caseLabel: "无业务案例 · 按报文和下行任务留痕",
    stateTitle: "系统日期与阶段变化",
    stateDescription:
      "按日终顺序展示营业阶段、日终阶段和新营业日三个阶段。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真 · 日终任务",
        sub: "日终批处理 / 手工切日",
        tag: "推进系统状态并生成 CCM.004.002",
      },
      receiverParty(
        "票据系统 · 业务办理渠道",
        "内部虚拟渠道或外部真实渠道",
        "接收系统状态通知",
        "目标渠道",
      ),
    ],
    steps: [
      internalStep({
        id: "ccm004-enter",
        title: "日终开始：进入 SS01 日终阶段",
        summary:
          "日终批处理先锁定业务日期状态，把系统状态从 SS00 营业阶段切到 SS01 日终阶段，并在同一事务内为目标渠道生成 CCM004。",
        chips: ["锁定日期状态", "SS00 → SS01", "生成 CCM004", "同事务"],
        bullets: [
          "报文携带 OrgnlSysDt=原业务日期、SysDt=当前业务日期、OrgnlSysSts=SS00、CurSysSts=SS01。",
          "已经处于 SS01 时再次触发日终不会重复发送进入日终通知。",
          "状态更新与报文留痕在同一事务内完成；状态版本冲突时整体回滚。",
        ],
        fields: [
          ["触发方式", "日终批处理开始时自动执行"],
          ["状态迁移", "SS00 营业阶段 → SS01 日终阶段"],
          ["目标渠道", "公共控制目标列表中的每个有效渠道"],
          ["报文生成", "每个目标渠道一条 CCM.004.002"],
          ["事务边界", "状态更新、报文留痕、Outbox 同事务"],
          ["后续动作", "执行五个日终收口任务"],
        ],
      }),
      msgStep({
        id: "ccm004-enter-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.004.002",
        messageName: "系统状态变更通知",
        messageNumber: 1,
        total: 2,
        title: "下发进入日终阶段通知",
        summary:
          "票交所向目标渠道下发 SS00→SS01 的系统状态变更通知，告知渠道当前进入日终阶段。",
        bullets: [
          "内部虚拟渠道只保存报文并标记 COMPLETED/NOT_REQUIRED，不创建 HTTP 下行任务。",
          "外部渠道登记 PENDING Outbox；未配置统一回调地址时跳过该渠道，不阻断日终。",
          "通知没有专用业务应答，渠道不回到 CCM004。",
        ],
        fields: CCM004_FIELDS,
      }),
      internalStep({
        id: "ccm004-switch",
        title: "切日：SS01 → 新营业日 SS00",
        summary:
          "五个收口任务全部成功后，票交所把业务日期推进到下一个营业日，系统状态回到 SS00，并再次为目标渠道生成 CCM004。",
        chips: ["收口任务校验", "SS01 → SS00", "业务日期 +1", "生成 CCM004"],
        bullets: [
          "切日前必须确认当前业务日的五个收口任务全部成功，未完成时拒绝切日。",
          "原系统日期为切日前业务日期，当前系统日期为切日后业务日期；原状态 SS01，当前状态 SS00。",
          "切日只能向前推进且目标日期必须是营业日；重复切到同一日期按幂等处理。",
        ],
        fields: [
          ["触发方式", "日终 BUSINESS_DATE_SWITCH 任务或手工切日"],
          ["状态迁移", "SS01 日终阶段 → SS00 营业阶段"],
          ["日期迁移", "原业务日期 → 下一个营业日"],
          ["前置条件", "五个收口任务全部成功"],
          ["报文生成", "每个目标渠道一条 CCM.004.002"],
          ["历史记录", "sim_business_date_switch"],
        ],
      }),
      msgStep({
        id: "ccm004-switch-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.004.002",
        messageName: "系统状态变更通知",
        messageNumber: 2,
        total: 2,
        title: "下发切日后的系统状态通知",
        summary:
          "票交所向目标渠道下发 SS01→SS00 的切日通知，携带切日前后的业务日期和系统状态。",
        bullets: [
          "该报文是日切完成的权威通知，但不会改变票据主档、清算结果或业务案例。",
          "同一渠道在一次完整日终中会先后收到进入日终和切日两条 CCM004。",
          "内部/外部路由与进入日终通知一致；外部渠道只登记下行任务，发送结果在异步下行页查看。",
        ],
        fields: CCM004_FIELDS,
      }),
    ],
    states: [
      {
        key: "ss00-before",
        tone: "before",
        role: "切日前",
        status: "SS00 营业阶段",
        circulation: null,
        event: "—",
        message: "—",
        note: "当前业务日处于营业阶段，日终任务尚未开始。",
      },
      {
        key: "ss01",
        tone: "current",
        role: "日终开始",
        status: "SS01 日终阶段",
        circulation: null,
        event: "SYSTEM_STATUS_CHANGED",
        message: "CCM.004.002",
        connector: "进入日终",
        note: "票交所锁定业务日期并执行五个收口任务。",
      },
      {
        key: "ss00-after",
        tone: "current",
        role: "切日完成",
        status: "SS00 新营业日",
        circulation: null,
        event: "BUSINESS_DATE_SWITCH",
        message: "CCM.004.002",
        connector: "切日",
        note: "业务日期推进到下一个营业日，系统状态回到营业阶段。",
      },
    ],
    stateNote:
      "CCM004 只维护系统日期和营业/日终阶段，不改变票据状态。完整日终会发送两条通知；只进入日终或只切日时只发送对应的一条。未配置外部回调地址的外部渠道会被跳过，不阻断切日。",
    rules: {
      description:
        "CCM004 的两次状态变更、逐渠道下发、外部渠道跳过和与 CCM001 的分工。",
      failure: {
        title: "失败分支",
        small: "不生成通知或回滚状态",
        chain: [
          "业务日期状态行缺失",
          "日终任务不是当前业务日期",
          "五个收口任务未全部成功（切日）",
          "业务日期状态版本冲突",
        ],
        examples:
          "常见原因：尚未初始化 sim_business_date、对非当前业务日期执行日终、切日前仍有收口任务失败、并发修改业务日期状态。外部渠道未配置回调地址只会被跳过，不会阻断日终。",
      },
      boundary: {
        title: "触达边界",
        text: "CCM004 按公共控制目标渠道逐条下发，不是 999999 广播；内部渠道只留痕，外部渠道通过统一下行地址真实投递。通知不携带票据明细，也不能替代日终任务执行结果。",
        next: "后续：在日终批处理页查看收口任务和切日历史",
      },
      extraRules: [
        {
          title: "与 CCM001 的区别",
          badge: "CCM001 / CCM004",
          text: "CCM001 只维护营业日和节假日日历，不推进系统业务日期；CCM004 才是日切时系统日期和 SS00/SS01 阶段变化的通知。",
        },
        {
          title: "两次通知",
          badge: "日终序列",
          text: "完整日终先发送 SS00→SS01，再发送 SS01→SS00；两条报文都按目标渠道各生成一条，不是一条报文广播给所有渠道。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function ccm005Flow() {
  return {
    id: "CCM.005",
    code: "CCM.005.002",
    shortCode: "CCM005",
    label: "渠道登录/退出",
    status: "available",
    level: "公共控制",
    summary:
      "业务办理渠道通过 CCM.005.002 申请登录或退出，票交所按渠道维护会话状态，生成 CCM.006.002 应答并返回渠道。登录和退出共用同一报文结构，操作类型 TM00 表示登录、TM01 表示退出；重复登录/退出按幂等成功处理。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 2,
    stateChangeLabel: "个会话状态变化",
    caseLabel: "无业务案例 · 按会话和事件留痕",
    stateTitle: "渠道会话状态",
    stateDescription:
      "按登录/退出顺序展示渠道会话在 LOGGED_IN、LOGGED_OUT 和 FORCED_OUT 之间的迁移。",
    parties: [
      initiatorParty(
        "票据系统 · 业务办理渠道",
        "机构渠道 / 登录或退出方",
        "发起 CCM.005.002",
      ),
      SIMULATOR_PARTY,
    ],
    steps: [
      requestStep({
        id: "ccm005-request",
        total: 2,
        code: "CCM.005.002",
        name: "登录/退出申请",
        title: "渠道提交登录或退出",
        summary:
          "渠道按当前操作类型组装 CCM005：TM00 申请登录，TM01 申请退出。报文头 SenderID 标识业务办理渠道。",
        bullets: [
          "ActnTp/TpMk 只允许 TM00 登录或 TM01 退出，XSD 和服务层都会校验。",
          "PtcptSgntr 在 up XSD 中必填，但本期只是结构占位，不做验签和身份认证。",
          "渠道代码必须是 6 位数字且不能是票交所自身；报文头渠道决定会话归属。",
          "同一渠道重复登录或重复退出按幂等成功处理，不会重复创建会话。",
        ],
        fields: CCM005_FIELDS,
      }),
      internalStep({
        id: "ccm005-transition",
        title: "锁定会话并执行状态机",
        summary:
          "票交所按渠道加锁读取或创建会话，根据 TM00/TM01 和当前状态计算目标状态，生成 CCM006，并登记会话事件和投递结果。",
        chips: ["渠道锁", "TM00 / TM01", "会话状态机", "CCM006", "Outbox"],
        bullets: [
          "TM00：LOGGED_OUT 或 FORCED_OUT → LOGGED_IN；已是 LOGGED_IN 时保持并记 DUPLICATE_LOGIN。",
          "TM01：LOGGED_IN 或 FORCED_OUT → LOGGED_OUT；已是 LOGGED_OUT 时记 DUPLICATE_LOGOUT。",
          "CCM005 状态、CCM006 报文、会话事件、会话行和 Outbox 在同一事务内提交。",
          "外部渠道未配置统一下行地址时整体回滚，不留下半登录状态。",
        ],
        fields: [
          ["会话表", "sim_channel_session"],
          ["事件表", "sim_channel_session_event"],
          ["会话状态", "LOGGED_IN / LOGGED_OUT / FORCED_OUT"],
          ["事件类型", "LOGIN_SUCCESS / DUPLICATE_LOGIN / LOGOUT_SUCCESS / DUPLICATE_LOGOUT"],
          ["应答报文", "CCM.006.002"],
          ["事务边界", "会话、事件、CCM006、Outbox 同事务"],
        ],
      }),
      msgStep({
        id: "ccm005-response",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "CCM.006.002",
        messageName: "登录/退出应答",
        messageNumber: 2,
        total: 2,
        title: "返回 CCM006 登录/退出应答",
        summary:
          "票交所向渠道返回 CCM006，回显原操作类型、处理结果码、处理说明和当前系统日期状态。",
        bullets: [
          "CCM006 的 down XSD 没有签名节点，不生成 CdesSgntr。",
          "内部虚拟渠道只保存应答并标记 COMPLETED/NOT_REQUIRED；外部渠道登记真实下行任务。",
          "CCM006 是登录/退出的唯一应答，不再额外发送 CIM001；渠道没有二次确认。",
        ],
        fields: CCM006_FIELDS,
      }),
    ],
    states: [
      {
        key: "logged-out-before",
        tone: "before",
        role: "登录前",
        status: "已退出 / 未登录",
        circulation: null,
        event: "—",
        message: "—",
        note: "渠道首次登录前按未登录处理；登录门禁默认开启，未登录业务报文会被拒绝（可在参数配置页关闭）。",
      },
      {
        key: "logged-in",
        tone: "current",
        role: "TM00 登录",
        status: "已登录",
        circulation: null,
        event: "LOGIN_SUCCESS / DUPLICATE_LOGIN",
        message: "CCM.006.002",
        connector: "TM00",
        note: "重复登录保持已登录；强制退出后重新登录也会回到已登录并清空强制退出时间。",
      },
      {
        key: "logged-out-after",
        tone: "current",
        role: "TM01 退出",
        status: "已退出",
        circulation: null,
        event: "LOGOUT_SUCCESS / DUPLICATE_LOGOUT",
        message: "CCM.006.002",
        connector: "TM01",
        note: "已登录或强制退出状态下执行退出都按幂等成功处理。",
      },
    ],
    stateNote:
      "会话状态只影响登录门禁，不改变票据状态和业务案例。登录门禁开启后，未登录渠道的业务报文返回 NOT_LOGGED_IN；CCM013 是唯一豁免，仍受 CCM014 故障门禁约束。",
    rules: {
      description:
        "登录/退出的状态机、幂等、CCM006 路由和登录门禁边界。",
      failure: {
        title: "失败分支",
        small: "会话和 CCM006 一起回滚",
        chain: [
          "渠道代码不是 6 位或等于票交所",
          "TpMk 不是 TM00 / TM01",
          "外部渠道未配置统一下行地址",
          "会话版本冲突或首次插入并发冲突",
        ],
        examples:
          "常见原因：报文头渠道为空、把票交所自身填成登录渠道、动作类型非法、外部渠道缺少 TICKET_SYSTEM_DOWNLINK_URL、同一渠道并发首次登录。",
      },
      boundary: {
        title: "触达边界",
        text: "登录/退出只处理渠道会话和 CCM006 应答，不验签、不做操作员身份认证，也不改变票据或资金。CCM006 按渠道路由：内部渠道本机记录，外部渠道登记真实 Outbox。",
        next: "后续：登录门禁开启时，业务报文先校验会话状态",
      },
      extraRules: [
        {
          title: "与 CCM007 的区别",
          badge: "主动退出 / 强制退出",
          text: "CCM005 是渠道主动申请登录或退出；CCM007 是票交所单方面强制渠道退出，不经过渠道申请，并写入 FORCED_LOGOUT 事件。",
        },
        {
          title: "登录门禁",
          badge: "默认开启",
          text: "登录门禁默认开启，可在参数配置页切换。开启后，除 CCM013 外的业务报文必须处于 LOGGED_IN；CCM014 故障门禁优先于登录门禁。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function ccm007Flow() {
  return {
    id: "CCM.007",
    code: "CCM.007.002",
    shortCode: "CCM007",
    label: "强制退出登录通知",
    status: "available",
    level: "公共控制",
    summary:
      "票交所通过公共控制页向指定渠道下发强制退出登录通知，报文只携带 MsgId 和退出原因 NtInf/Cnts，没有签名节点，也没有渠道应答。报文生成与目标会话置为 FORCED_OUT 在同一事务内完成。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "个渠道会话状态",
    caseLabel: "无业务案例 · 按报文和会话事件留痕",
    stateTitle: "强制退出会话状态",
    stateDescription:
      "展示目标渠道从原会话状态被票交所强制置为 FORCED_OUT 的结果。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真 · 公共控制台",
        tag: "发起强制退出并更新会话",
      },
      receiverParty(
        "票据系统 · 目标渠道",
        "内部虚拟渠道或外部真实渠道",
        "接收强制退出通知",
        "目标渠道",
      ),
    ],
    steps: [
      internalStep({
        id: "ccm007-prepare",
        title: "生成 CCM007 并锁定目标会话",
        summary:
          "公共控制台选择目标渠道并填写 1—150 字退出原因，票交所按 down XSD 生成 CCM007，同时锁定该渠道的会话行。",
        chips: ["目标渠道", "退出原因", "生成 CCM007", "锁定会话"],
        bullets: [
          "报文 MainBody 只包含 MsgId 和 NtInf/Cnts，退出原因不能为空且最多 150 字。",
          "CCM007 的 down XSD 没有签名节点，不生成 CdesSgntr。",
          "目标渠道必须是 6 位数字且不能是票交所；目标可以是内部虚拟渠道或外部渠道。",
          "生成报文、登记内部记录或 Outbox、更新会话、写事件在同一事务内完成。",
        ],
        fields: CCM007_FIELDS,
      }),
      msgStep({
        id: "ccm007-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.007.002",
        messageName: "强制退出登录通知",
        messageNumber: 1,
        total: 1,
        title: "向目标渠道下发强制退出通知",
        summary:
          "票交所把强制退出通知发送给目标渠道；渠道没有应答报文，也不需要返回确认。",
        bullets: [
          "内部虚拟渠道只保存报文并标记 COMPLETED/NOT_REQUIRED，不创建 HTTP 下行任务。",
          "外部渠道登记真实 Outbox；HTTP 投递结果在异步下行页查看。",
          "通知只表达票交所单方面强制退出，不代表渠道主动执行了 TM01 退出。",
        ],
        fields: CCM007_FIELDS,
      }),
      internalStep({
        id: "ccm007-session",
        title: "同事务置 FORCED_OUT 并写事件",
        summary:
          "票交所把目标渠道会话置为强制退出，记录强制退出时间和退出时间，并追加 FORCED_LOGOUT 事件。",
        chips: ["FORCED_OUT", "FORCED_LOGOUT", "保留原摘要", "无应答"],
        bullets: [
          "会话已登录、已退出或从未创建过时，都会得到或创建对应会话行并置为 FORCED_OUT。",
          "保留最近一次 CCM005/CCM006 请求和应答摘要，不改写成渠道主动退出。",
          "强制退出的渠道不能通过登录门禁，重新执行 TM00 登录成功后恢复 LOGGED_IN。",
        ],
        fields: [
          ["会话状态", "FORCED_OUT"],
          ["强制退出时间", "forced_out_at"],
          ["退出时间", "logout_at"],
          ["事件类型", "FORCED_LOGOUT"],
          ["原 CCM005/006 摘要", "保留，不改写"],
          ["重新登录", "TM00 成功后恢复 LOGGED_IN"],
          ["事务边界", "CCM007、Outbox、会话、事件同事务"],
          ["业务应答", "无"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "强制退出前",
        status: "已登录 / 已退出 / 未登录",
        circulation: null,
        event: "—",
        message: "—",
        note: "目标渠道可能处于任意会话状态，甚至尚未创建会话行。",
      },
      {
        key: "forced-out",
        tone: "current",
        role: "强制退出",
        status: "FORCED_OUT",
        circulation: null,
        event: "FORCED_LOGOUT",
        message: "CCM.007.002",
        connector: "CCM007",
        note: "强制退出时间、退出时间和事件与报文生成同事务提交。",
      },
    ],
    stateNote:
      "CCM007 只改变渠道会话状态，不改变票据、资金或业务案例。下行投递是异步的，但会话强制退出在报文生成事务内立即生效；外部投递失败不会撤销已生成的强制退出状态。",
    rules: {
      description:
        "强制退出的报文结构、会话更新、无应答和与主动退出的边界。",
      failure: {
        title: "失败分支",
        small: "报文、Outbox 和会话一起回滚",
        chain: [
          "目标渠道不是 6 位或等于票交所",
          "退出原因为空或超过 150 字",
          "外部渠道未配置统一下行地址",
          "会话版本冲突",
        ],
        examples:
          "常见原因：未填写退出原因、目标渠道代码非法、外部渠道缺少 TICKET_SYSTEM_DOWNLINK_URL、同一渠道会话被并发修改。",
      },
      boundary: {
        title: "触达边界",
        text: "CCM007 只触达单个目标渠道，不广播；报文无签名、无应答。内部渠道只留痕，外部渠道登记真实 Outbox。强制退出不会替渠道执行任何业务动作。",
        next: "后续：渠道重新登录后恢复业务受理",
      },
      extraRules: [
        {
          title: "与 CCM005 TM01 的区别",
          badge: "强制 / 主动",
          text: "CCM005 TM01 是渠道主动申请退出，事件为 LOGOUT_SUCCESS；CCM007 是票交所单方面强制退出，事件为 FORCED_LOGOUT，且不产生 CCM006 应答。",
        },
        {
          title: "登录门禁",
          badge: "FORCED_OUT",
          text: "FORCED_OUT 与 LOGGED_OUT 一样不能通过登录门禁；只有重新登录成功才恢复 LOGGED_IN，CCM013 仍按登录门禁豁免处理。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function ccm013DownFlow() {
  return {
    id: "CCM.013-DOWN",
    code: "CCM.013.002",
    shortCode: "CCM013 下行",
    label: "数字证书绑定通知（下行）",
    status: "available",
    level: "公共控制",
    summary:
      "票交所向单个渠道或全市场广播下发数字证书绑定通知，用票交所当前自签名 SM2 证书对报文 MainBody 生成 PKCS#7 签名并写入 CdesSgntr。该报文只用于证书告知或更换，不写渠道证书注册表，也不要求渠道应答。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "条报文留痕",
    caseLabel: "无业务案例 · 按报文和下行任务留痕",
    stateTitle: "证书通知与路由状态",
    stateDescription:
      "展示 CCM013 下行报文生成、PKCS#7 签名和单渠道/广播路由结果。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真 · 公共控制台",
        tag: "用票交所当前证书签名",
      },
      receiverParty(
        "票据系统 · 接收渠道",
        "单渠道或 999999 全市场广播",
        "接收证书通知并验证签名",
        "接收渠道",
      ),
    ],
    steps: [
      internalStep({
        id: "ccm013-down-sign",
        title: "生成 CCM013 并用票交所证书签名",
        summary:
          "票交所按页面选择组装 CertNtfctnInf/ChngTp 和可选 ExtInfs，提取 MainBody 后用票交所当前 SM2 证书生成 PKCS#7 SignedData。",
        chips: ["CC00 / CC02", "PKCS#7", "CdesSgntr", "SHA-256 指纹"],
        bullets: [
          "ChngTp 只允许 CC00 新增/更换和 CC02 撤销；CC01 不适用于 CCM013。",
          "签名覆盖 <MainBody> 原始文本，PKCS#7 内嵌票交所当前自签名证书。",
          "XSD 没有独立公钥字段，接收渠道从 PKCS#7 的签名者证书中取公钥。",
          "签名值上限 10000 字符；签名证书指纹在页面和发送提示中展示。",
        ],
        fields: CCM013_DOWN_FIELDS,
      }),
      msgStep({
        id: "ccm013-down-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.013.002",
        messageName: "数字证书绑定通知",
        messageNumber: 1,
        total: 1,
        title: "下发证书通知（单渠道或广播）",
        summary:
          "票交所把证书通知发送给单个渠道，或按接收方 999999 向所有直连渠道广播；渠道验签后更新本地票交所证书信任。",
        bullets: [
          "单渠道内部渠道只留痕；单渠道外部渠道登记一条 Outbox。",
          "全市场广播的报文头接收方和 OrigReceiver 固定为 999999，存在外部渠道时只登记一条广播 Outbox。",
          "CCM013 不写 sim_channel_certificate；证书注册表只由渠道上送 CC00/CC02 时更新。",
          "渠道没有应答报文，票交所不等待回执。",
        ],
        fields: CCM013_DOWN_FIELDS,
      }),
    ],
    states: [
      {
        key: "not-generated",
        tone: "before",
        role: "下发前",
        status: "未生成",
        circulation: null,
        event: "—",
        message: "—",
        note: "尚未选择下发范围和证书变更类型。",
      },
      {
        key: "signed",
        tone: "current",
        role: "报文生成",
        status: "已用票交所证书签名",
        circulation: null,
        event: "MESSAGE_RECORDED",
        message: "CCM.013.002",
        connector: "PKCS#7",
        note: "CdesSgntr 内嵌票交所当前自签名证书，签名覆盖 MainBody。",
      },
      {
        key: "routed",
        tone: "current",
        role: "路由完成",
        status: "内部已记录 / 外部待发送",
        circulation: null,
        event: "COMPLETED / GENERATED",
        message: "CCM.013.002",
        connector: "单渠道 / 广播",
        note: "广播使用接收方 999999，并且只登记一条下行任务。",
      },
    ],
    stateNote:
      "CCM013 下行是证书告知，不是证书绑定结果。接收渠道是否信任该证书由渠道侧决定；模拟器只在渠道上送 CC00/CC02 时维护 sim_channel_certificate。",
    rules: {
      description:
        "CCM013 下行的变更类型、PKCS#7 签名、单渠道/广播和证书注册边界。",
      failure: {
        title: "失败分支",
        small: "不生成报文或回滚下行任务",
        chain: [
          "ChngTp 不是 CC00 / CC02",
          "广播时指定了单一目标渠道",
          "单渠道目标为空或不可用",
          "存在外部渠道但未配置统一下行地址",
          "PKCS#7 签名生成失败或超过长度上限",
        ],
        examples:
          "常见原因：变更类型非法、广播请求携带 targetChannelCode、外部渠道缺少 TICKET_SYSTEM_DOWNLINK_URL、证书文件损坏导致签名失败。",
      },
      boundary: {
        title: "触达边界",
        text: "CCM013 下行只触达接收渠道，不写证书注册表，也不产生业务案例。单渠道走内部记录或真实 Outbox；广播接收方 999999，外部渠道只登记一条广播 Outbox。",
        next: "对应上行流程：渠道通过 CCM013 上送证书后，票交所才登记绑定关系",
      },
      extraRules: [
        {
          title: "与上行的分工",
          badge: "下行告知 / 上行绑定",
          text: "下行 CCM013 用票交所证书签署，告诉渠道票交所当前证书；上行 CCM013 用渠道证书签署，票交所验签后才写入 sim_channel_certificate。",
        },
        {
          title: "广播语义",
          badge: "999999",
          text: "全市场广播只适用于票交所更换证书等场景；报文头接收方和 OrigReceiver 固定 999999，不按渠道逐条生成。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function ccm013UpFlow() {
  return {
    id: "CCM.013-UP",
    code: "CCM.013.002",
    shortCode: "CCM013 上行",
    label: "数字证书绑定通知（上行）",
    status: "available",
    level: "公共控制",
    summary:
      "渠道用本机 SM2 证书对 CCM.013.002 的 MainBody 生成 PKCS#7 签名，通过 PtcptSgntr 上送 CC00 新增/更换或 CC02 撤销。票交所验签、验证自签名和有效期后，登记或撤销渠道证书，并返回 CIM.001.002 成功或失败确认。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "条证书绑定/撤销记录",
    caseLabel: "无业务案例 · 按证书注册记录留痕",
    stateTitle: "渠道证书绑定状态",
    stateDescription:
      "展示 CC00 绑定/更换和 CC02 撤销两条互斥分支的结果。",
    parties: [
      initiatorParty(
        "票据系统 · 上报渠道",
        "机构渠道 / 证书持有方",
        "发起 CCM.013.002 并上送证书",
      ),
      SIMULATOR_PARTY,
    ],
    steps: [
      requestStep({
        id: "ccm013-up-request",
        total: 2,
        code: "CCM.013.002",
        name: "数字证书绑定通知",
        title: "渠道上送证书或撤销申请",
        summary:
          "渠道用本机证书对 MainBody 签名并提交 CC00 或 CC02；证书公钥随 PKCS#7 签名者证书携带，不单独放在业务字段中。",
        bullets: [
          "ChngTp 只允许 CC00 新增/更换和 CC02 撤销；CC01 变更不适用于 CCM013。",
          "PtcptSgntr 是带签名者证书的 PKCS#7 SignedData，签名覆盖 MainBody 原始文本。",
          "报文头 SenderID 必须是对应 6 位渠道代码，票交所用它定位证书和注册表记录。",
          "CCM013 是登录门禁的唯一豁免，可以在未登录时上送；但仍受 CCM014 故障门禁约束。",
        ],
        fields: CCM013_UP_FIELDS,
      }),
      internalStep({
        id: "ccm013-up-verify",
        title: "验签并登记或撤销渠道证书",
        summary:
          "票交所从原始载荷提取 MainBody，验 PKCS#7 签名和签名者证书，再用 ChngTp 决定绑定新证书或撤销当前生效证书。",
        chips: ["PKCS#7 验签", "证书自签名", "有效期", "CC00 绑定", "CC02 撤销", "CIM001"],
        bullets: [
          "先校验 ChngTp 和渠道代码，再验证签名内容与 MainBody 完全一致。",
          "签名者证书必须是自签名证书且在校验有效期内；本期不做 CA 信任链、CRL/OCSP。",
          "CC00：绑定新证书；同一证书重复上送幂等；替换旧证书时旧行标记 REPLACED。",
          "CC02：只允许撤销当前 ACTIVE 证书；成功后状态为 REVOKED；没有生效证书时返回失败确认。",
          "验签或业务校验失败时不写证书状态，但必须生成失败 CIM001 并保留原报文 REJECTED 状态。",
        ],
        fields: [
          ["验签算法", "SM3withSM2 / PKCS#7 SignedData"],
          ["签名范围", "<MainBody> 原始文本"],
          ["签名者证书", "渠道自签名 SM2 证书，随签名携带"],
          ["证书校验", "自签名验签 + 有效期"],
          ["CC00 结果", "ACTIVE；旧证书 REPLACED"],
          ["CC02 结果", "REVOKED"],
          ["失败结果", "不写证书状态，原报文 REJECTED"],
          ["事务边界", "证书、CIM001、原报文状态同事务"],
        ],
      }),
      msgStep({
        id: "ccm013-up-confirmation",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "CIM.001.002",
        messageName: "通用业务确认",
        messageNumber: 2,
        total: 2,
        title: "返回 CIM001 成功或失败确认",
        summary:
          "票交所向上报渠道返回 CIM001，说明证书绑定、撤销或失败原因；失败确认同样落库并关联原 CCM013。",
        bullets: [
          "成功确认说明为“渠道数字证书绑定成功”或“渠道数字证书撤销成功”。",
          "失败确认保留具体验签或业务校验原因，原 CCM013 处理状态置为 REJECTED。",
          "CIM001 按渠道路由：内部渠道本机记录，外部渠道登记真实 Outbox。",
          "CIM001 只确认证书处理结果，不改变票据、资金或业务案例。",
        ],
        fields: CIM001_CERT_FIELDS,
      }),
    ],
    states: [
      {
        key: "unbound",
        tone: "before",
        role: "上送前",
        status: "未绑定 / 无生效证书",
        circulation: null,
        event: "—",
        message: "—",
        note: "渠道尚未上送证书，或当前生效证书已被撤销。",
      },
      {
        key: "active",
        tone: "current",
        role: "CC00 新增/更换",
        status: "ACTIVE 当前生效",
        circulation: null,
        event: "CERTIFICATE_BOUND",
        message: "CCM.013.002 + CIM.001.002",
        connector: "CC00",
        note: "同一证书重复上送幂等；替换时旧证书标记 REPLACED，新证书为 ACTIVE。",
      },
      {
        key: "revoked",
        tone: "current",
        role: "CC02 撤销",
        status: "REVOKED 已撤销",
        circulation: null,
        event: "CERTIFICATE_REVOKED",
        message: "CCM.013.002 + CIM.001.002",
        connector: "CC02",
        note: "只能撤销当前 ACTIVE 证书；撤销后渠道需重新上送 CC00 才能继续使用证书。",
      },
    ],
    stateNote:
      "CC00 和 CC02 是互斥分支，不是先后连续状态。证书注册表同一渠道最多一条 ACTIVE；私钥只保存在本机 runtime-keys/certificates，不进入数据库、报文或接口响应。",
    rules: {
      description:
        "CCM013 上行的验签、CC00/CC02 分支、CIM001 确认和登录门禁例外。",
      failure: {
        title: "失败分支",
        small: "返回失败 CIM001，不写证书状态",
        chain: [
          "ChngTp 不是 CC00 / CC02",
          "报文头渠道不是 6 位数字",
          "原始载荷缺失或 MainBody 无法提取",
          "PKCS#7 验签失败 / 证书过期 / 自签名校验失败",
          "CC02 当前没有生效证书，或撤销证书不一致",
        ],
        examples:
          "常见原因：渠道证书被替换后仍用旧私钥签名、签名覆盖内容与 MainBody 不一致、证书过期、未先上送 CC00 就执行 CC02、报文头渠道与证书归属不一致。",
      },
      boundary: {
        title: "触达边界",
        text: "CCM013 上行只触达上报渠道：票交所返回 CIM001，不向其他渠道转发证书信息。验签失败也必须留痕并返回失败确认，不能静默忽略。登录门禁豁免不代表故障门禁豁免。",
        next: "后续：在公共控制页证书面板查看 ACTIVE / REPLACED / REVOKED 历史",
      },
      extraRules: [
        {
          title: "证书公钥的位置",
          badge: "PKCS#7",
          text: "CCM013 XSD 没有独立公钥字段，渠道证书公钥随 PtcptSgntr 的 PKCS#7 签名者证书携带；票交所从证书取公钥验签并登记指纹。",
        },
        {
          title: "与 PKM 密钥的区别",
          badge: "CCM013 / PKM",
          text: "CCM013 管理 X.509 数字证书绑定；PKM.001/PKM.003 管理系统加密公钥交付和渠道加密公钥登记。两套密钥材料、存储表和接口互不替代。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function ccm014Flow() {
  return {
    id: "CCM.014",
    code: "CCM.014.002",
    shortCode: "CCM014",
    label: "故障通知（全市场广播）",
    status: "available",
    level: "公共控制",
    summary:
      "票交所通过公共控制页向所有直连渠道广播渠道故障或恢复正常通知。报文头接收方和 OrigReceiver 固定为 999999，StsInf/Tp 取 FA00 故障或 FA01 正常，NdInf/MbrId 列出被通知渠道；报文生成与这些渠道的运行状态更新同事务完成。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "个渠道运行状态",
    caseLabel: "无业务案例 · 按广播报文和 MbrId 状态留痕",
    stateTitle: "渠道运行状态与故障门禁",
    stateDescription:
      "展示被通知渠道从正常 FA01 切到故障 FA00，以及后续恢复受理的入口。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真 · 公共控制台",
        tag: "生成 999999 全市场广播",
      },
      receiverParty(
        "全市场直连渠道",
        "报文接收方固定 999999",
        "接收故障 / 恢复广播",
        "直连渠道",
      ),
    ],
    steps: [
      internalStep({
        id: "ccm014-broadcast",
        title: "生成广播并同事务更新运行状态",
        summary:
          "票交所按页面填写生成一条接收方为 999999 的 CCM014，并按 NdInf/MbrId 更新渠道运行状态；存在外部渠道时只登记一条广播 Outbox。",
        chips: ["FA00 / FA01", "999999 广播", "NdInf/MbrId", "状态更新", "同事务"],
        bullets: [
          "StsInf/Tp：FA00 表示故障，FA01 表示恢复正常运行。",
          "NdInf/MbrId 可一次列出 1—100 个 6 位渠道；状态更新对象是这些 MbrId，不是广播接收方 999999。",
          "CCM014 的 down XSD 没有签名节点，不生成 CdesSgntr。",
          "存在外部直连渠道时必须配置统一下行地址，并且只登记一条广播 Outbox；全部为内部渠道时只在本机记录。",
        ],
        fields: CCM014_FIELDS,
      }),
      msgStep({
        id: "ccm014-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CCM.014.002",
        messageName: "故障通知",
        messageNumber: 1,
        total: 1,
        title: "向全市场广播故障或恢复通知",
        summary:
          "票交所把一条 CCM014 广播给所有直连渠道，报文头接收方和 OrigReceiver 都是 999999，渠道没有应答。",
        bullets: [
          "报文只表达渠道运行状态变化，不携带票据、金额或业务案例。",
          "外部渠道的 HTTP 投递结果在异步下行页查看；投递失败不会回滚已写入的运行状态。",
          "接收渠道按 MbrId 判断哪些渠道被通知，不能把 999999 当成某个具体渠道。",
        ],
        fields: CCM014_FIELDS,
      }),
      internalStep({
        id: "ccm014-gate",
        title: "故障门禁生效或解除",
        summary:
          "状态更新后，FA00 渠道的后续入站报文在登录门禁和业务处理之前被拒绝；收到 FA01 后重新受理。",
        chips: ["FA00 → CHANNEL_FAULT", "FA01 → 恢复受理", "先于登录门禁", "不删业务数据"],
        bullets: [
          "故障门禁位于统一入站事务的登录门禁、企业报备和业务处理器之前。",
          "FA00 渠道的入站报文返回 REJECTED/CHANNEL_FAULT，不执行任何业务副作用。",
          "FA01 恢复后重新受理；故障期间已存在的报文和业务数据不会被删除。",
          "CCM013 虽然豁免登录门禁，但仍受 CCM014 故障门禁约束。",
        ],
        fields: [
          ["运行状态表", "sim_channel_operating_status"],
          ["状态值", "FA00 故障 / FA01 正常"],
          ["故障入站结果", "REJECTED / CHANNEL_FAULT"],
          ["恢复方式", "再次发送 FA01 广播"],
          ["门禁顺序", "故障门禁 → 登录门禁 → 企业报备 → 业务处理"],
          ["业务影响", "只拒绝入站，不删除既有报文和业务数据"],
        ],
      }),
    ],
    states: [
      {
        key: "normal",
        tone: "before",
        role: "通知前",
        status: "FA01 正常运行",
        circulation: null,
        event: "—",
        message: "—",
        note: "渠道未登记运行状态时按正常放行。",
      },
      {
        key: "fault",
        tone: "current",
        role: "故障通知",
        status: "FA00 故障",
        circulation: null,
        event: "CHANNEL_FAULT",
        message: "CCM.014.002",
        connector: "FA00",
        note: "被通知渠道的入站报文在业务处理前被拒绝；发送 FA01 后恢复受理。",
      },
    ],
    stateNote:
      "CCM014 的广播接收方是 999999，但状态更新对象是 NdInf/MbrId 列出的渠道。故障门禁只拒绝入站，不删除数据；恢复时必须再次发送 FA01 广播，不能通过重新登录绕过。",
    rules: {
      description:
        "CCM014 的全市场广播、MbrId 状态更新、故障门禁和路由边界。",
      failure: {
        title: "失败分支",
        small: "报文、Outbox 和状态一起回滚",
        chain: [
          "StsInf/Tp 不是 FA00 / FA01",
          "MbrId 为空、重复或不是 6 位",
          "指定了单一目标渠道（CCM014 不允许）",
          "存在外部渠道但未配置统一下行地址",
          "运行状态更新失败",
        ],
        examples:
          "常见原因：状态类型非法、MbrId 重复、把 999999 填进被通知渠道、扩展属性缺名称或值、外部渠道缺少 TICKET_SYSTEM_DOWNLINK_URL。",
      },
      boundary: {
        title: "触达边界",
        text: "CCM014 只有一条广播报文，接收方 999999；状态作用于 MbrId 渠道。内部渠道全部只留痕，外部渠道只登记一条广播 Outbox。通知不改变票据状态，也不代表渠道已确认收到。",
        next: "后续：故障渠道的入站报文被拒绝，发送 FA01 后恢复",
      },
      extraRules: [
        {
          title: "广播接收方 ≠ 状态对象",
          badge: "999999",
          text: "报文头接收方固定 999999，表示全市场广播；真正被置为 FA00/FA01 的是 NdInf/MbrId 中列出的渠道。不要把 999999 当成故障渠道。",
        },
        {
          title: "与登录门禁的顺序",
          badge: "CHANNEL_FAULT",
          text: "故障门禁先于登录门禁执行；即使渠道已登录，只要处于 FA00，入站报文仍返回 CHANNEL_FAULT。CCM013 也不能绕过故障门禁。",
        },
      ],
    },
    note: FLOW_NOTE,
  };
}

function nes001Flow() {
  return {
    id: "NES.001",
    code: "NES.001.001",
    shortCode: "NES.001",
    label: "出票信息登记",
    status: "available",
    level: "入门",
    summary:
      "出票人通过票据系统向票交所提交出票信息登记申请。票交所校验票据要素、生成 30 位票据（包）号和子票区间，建立票据主档后，通过 CIM.001.002 把登记结果返回出票人渠道。本流程是票据生命周期的起点，只涉及出票人和票交所两方。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 1,
    businessCase: "ISSUANCE",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "出",
        role: "出票人",
        name: "票据系统 · 出票人渠道",
        sub: "机构 A / 渠道 100000",
        tag: "发起 NES.001.001",
        shortName: "出票人",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "接收申请并回执",
        shortName: "票交所仿真",
      },
    ],
    steps: [
      requestStep({
        id: "issue-request",
        total: 2,
        code: "NES.001.001",
        name: "出票信息登记申请",
        title: "提交出票信息登记申请",
        summary:
          "票据系统按 CPES 上行报文格式提交出票人、承兑人、收款人、金额和日期等票据要素。",
        bullets: [
          "报文头声明发送参与者为出票人渠道、接收参与者为票交所（000000）。",
          "报文体包含 DwrInf、BusiInf、DraftBasicInf、DraftInf、AcptPsnInf 和 PyeeInf。",
          "出票阶段不填写票据包号 CdNo 和子票区间 CdRange，由票交所登记后生成。",
          "报文先通过 191 字节报文头、XML 安全解析、方向 XSD 和报文 ID 防重校验。",
        ],
        fields: [
          ["报文编号", "NES.001.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["票据介质", "ME02（CPES 电票）"],
          ["票据种类", "AC01 银票/财票；AC02 商票"],
          ["票据金额", "CdAmt；标准金额 StdAmt=0.01 CNY"],
          ["日期约束", "出票日=当前工作日；到期日≤6 个月"],
          ["分包标识", "CdSplit=0 不可分包；1 可分包"],
          ["业务种类", "BC01 出票信息登记"],
        ],
      }),
      internalStep({
        id: "issue-register",
        title: "校验、登记并生成票据包",
        summary:
          "模拟器在单个事务内完成业务校验、包号与子票区间生成、票据主档和状态事件写入。",
        chips: [
          "协议边界",
          "业务校验",
          "包号生成",
          "主档落库",
          "状态事件",
          "结果回执",
        ],
        bullets: [
          "校验介质、票种、出票日/到期日、金额、标准金额、分包标识和承兑人类型。",
          "生成 30 位票据（包）号：种类标识 + 12 位支付系统行号 + 8 位登记日期 + 8 位流水 + 1 位校验码。",
          "可分包票据按 CdAmt ÷ 0.01 计算子票区间；不可分包票据固定为 0。",
          "建立票据主档（已出票 / 待收票）、状态事件（ISSUE_REGISTERED）和业务案例（ISSUANCE / COMPLETED / ISSUED）。",
          "生成成功或失败结果，并在同一事务内把包号和子票区间回写到原报文与确认报文。",
        ],
        fields: [
          ["票据状态", "已出票"],
          ["流通标志", "待收票"],
          ["状态事件", "ISSUE_REGISTERED"],
          ["业务案例", "ISSUANCE · COMPLETED · ISSUED"],
          ["持票人", "出票人（登记后）"],
          ["承兑状态", "未承兑（等待 NES.002）"],
          ["包号示例", "5 100000000001 20261113 00000001 0"],
          ["子票区间示例", "000000000001,000000100000"],
        ],
      }),
      msgStep({
        id: "issue-result",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "CIM.001.002",
        messageName: "通用业务确认",
        messageNumber: 2,
        total: 2,
        title: "返回出票信息登记结果",
        summary:
          "票交所通过通用业务确认报文把处理结果、票据包号和子票区间返回出票人渠道。",
        bullets: [
          "成功：PrcCd=R0I000000，Note1 返回票据包号，Note2 返回子票区间。",
          "失败：PrcCd=R0O100001，附失败原因；原 NES.001.001 标记为 REJECTED，不创建票据主档。",
          "确认报文与申请报文通过父子关系关联，可在报文查询中查看完整对话链。",
          "确认报文直接回到出票人渠道；内部渠道由模拟器内部处理，机构 A 或外部渠道走统一回调地址。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 出票人渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["确认内容", "处理结果、票据包号、子票区间"],
          ["报文关系", "CIM.001.002 ← NES.001.001"],
          ["业务结果", "SUCCESS / FAILURE"],
          ["票据状态", "成功：已出票 / 待收票"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "流程开始前",
        status: "无票据主档",
        circulation: "—",
        event: "—",
        message: "—",
        note: "票据尚未登记，不存在票据包号和子票区间。",
      },
      {
        key: "issued",
        tone: "current",
        role: "出票登记成功",
        status: "已出票",
        circulation: "待收票",
        event: "ISSUE_REGISTERED",
        message: "NES.001.001",
        connector: "登记成功",
        note: "票据主档、角色关系和业务案例在同一事务内建立。",
      },
      {
        key: "accepted",
        tone: "planned",
        role: "后续：提示承兑",
        status: "已承兑",
        circulation: "待收票",
        event: "ACCEPTANCE_SIGNED",
        message: "NES.002.001",
        connector: "后续",
        note: "本流程不触发；承兑人从提示承兑开始进入报文链。",
      },
    ],
    stateNote:
      "出票登记成功后票据处于“已出票 / 待收票”；承兑状态仍为“未承兑”，持票人为出票人。状态事件与票据主档、报文索引在同一事务内写入，避免出现“有状态无报文”或“有报文无状态”。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.001.001 校验失败",
          "不创建票据主档",
          "原报文标记 REJECTED",
          "CIM.001.002 返回 R0O100001",
        ],
        examples:
          "常见原因：介质非 ME02、票种与承兑人类型不匹配、StdAmt≠0.01、到期日超过 6 个月、出票日非当前工作日、出票阶段携带包号。",
      },
      boundary: {
        title: "触达边界",
        text: "NES.001 只在出票人渠道和票交所之间完成登记与回执，不向承兑人或收款人下发报文。承兑人从 NES.002.001 提示承兑开始进入链路，届时票交所会转发 CIM.003.002 并下发 CIM.025.001。",
        next: "下一步：NES.002.001 提示承兑",
      },
    },
    note: FLOW_NOTE,
  };
}

function nes002Flow() {
  const total = 7;
  return {
    id: "NES.002",
    code: "NES.002.001",
    shortCode: "NES.002",
    label: "提示承兑",
    status: "available",
    level: "进阶",
    summary:
      "出票人通过票据系统发起提示承兑申请，票交所受理后向承兑人转发并下发票据详情；承兑人签收后，票交所把最终结果返回发起方。受理确认只代表申请进入处理，不代表承兑成功。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "ACCEPTANCE",
    parties: [
      initiatorParty(
        "票据系统 · 出票人渠道",
        "机构 A / 渠道 100000",
        "发起 NES.002.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "承兑人 · 交易对手机构",
        "虚拟机构 B / 承兑人渠道",
        "接收转发与详情",
        "承兑人",
      ),
    ],
    steps: [
      requestStep({
        id: "acceptance-request",
        total,
        code: "NES.002.001",
        name: "提示承兑申请",
        title: "提交提示承兑申请",
        summary:
          "出票人渠道提交票据包号、子票区间、金额和承兑人信息，申请承兑人签收。",
        bullets: [
          "业务种类为 BC02 提示承兑，票据必须处于已出票 / 待收票。",
          "出票人、包号、金额和子票区间必须与出票登记一致。",
          "票据系统只提交申请，不直接改变承兑结果。",
        ],
        fields: [
          ["报文编号", "NES.002.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC02 提示承兑"],
          ["票据状态", "已出票 / 待收票"],
          ["关键校验", "出票人、包号、金额、子票区间与出票登记一致"],
          ["承兑人", "AcptPsnInf 指定的承兑人机构"],
          ["申请渠道", "报文头实际发送参与者"],
        ],
      }),
      internalStep({
        id: "acceptance-apply",
        title: "受理申请并把票据置为处理中",
        summary:
          "票交所完成业务校验，创建 ACCEPTANCE 业务案例，并把流通标志改为处理中，准备回执、转发和详情。",
        chips: ["受理校验", "状态处理中", "业务案例", "回执/转发/详情"],
        bullets: [
          "校验票据状态、出票人、包号、金额、子票区间和承兑人信息。",
          "流通标志由待收票改为处理中，票据状态仍为已出票。",
          "创建 ACCEPTANCE 业务案例，当前步骤为 APPLICATION_ACCEPTED。",
          "后续 CIM.001.002、CIM.003.002 和 CIM.025.001 都关联同一业务案例。",
        ],
        fields: [
          ["票据状态", "已出票"],
          ["流通标志", "处理中"],
          ["状态事件", "ACCEPTANCE_APPLIED"],
          ["业务案例", "ACCEPTANCE"],
          ["当前步骤", "APPLICATION_ACCEPTED"],
          ["同机构标志", "按实际发送渠道与承兑人渠道比较"],
        ],
      }),
      receiptStep({
        id: "acceptance-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所先确认申请已受理，不代表承兑成功；最终结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“提示承兑申请已受理”。",
          "受理确认与最终承兑结果分离，避免把受理误读为承兑成功。",
          "确认报文回到实际票据系统渠道。",
        ],
      }),
      forwardStep({
        id: "acceptance-forward",
        total,
        messageName: "通用业务转发",
        title: "向承兑人转发申请",
        summary:
          "票交所把原申请正文转发给承兑人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.002.001 正文。",
          "目标为票据主档中的承兑人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "acceptance-detail",
        total,
        title: "下发票据详细信息",
        summary:
          "向承兑人提供票据状态、流通标志、持票人、金额和到期日等详情，便于签收判断。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已出票、流通标志为处理中。",
          "详情报文参与下行 XSD 强校验。",
        ],
      }),
      receiverResponseStep({
        id: "acceptance-response",
        total,
        title: "承兑人签收或拒绝",
        summary:
          "承兑人返回签收结果；虚拟机构 B 可按默认应答策略自动生成，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意承兑，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002 并保留报文留痕。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "上行 · 承兑人 → 票交所"],
          ["签收结果", "SU00 同意 / SU01 拒绝"],
          ["应答方", "承兑人"],
          ["关联报文", "CIM.003.002"],
          ["业务结果", "同意承兑 / 拒绝承兑"],
        ],
      }),
      receiverAckStep({
        id: "acceptance-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向承兑人确认其应答报文已接收。",
        bullets: [
          "处理码 R0I000000。",
          "该确认不代表票据已承兑，最终结果发给发起方。",
        ],
      }),
      finalResultStep({
        id: "acceptance-result",
        total,
        title: "返回最终承兑结果",
        summary:
          "票交所把承兑结果返回发起方；成功则票据进入已承兑 / 待收票。",
        bullets: [
          "SU00 成功 → 已承兑 / 待收票。",
          "SU01 拒绝 → 恢复已出票 / 待收票。",
          "票据状态、状态事件和业务案例在同一事务内更新。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 同意 / SU01 拒绝"],
          ["票据状态", "已承兑/待收票 或 已出票/待收票"],
          ["状态事件", "ACCEPTANCE_ACCEPTED / ACCEPTANCE_REJECTED"],
          ["业务案例", "COMPLETED / REJECTED"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "提示承兑前",
        status: "已出票",
        circulation: "待收票",
        event: "ISSUE_REGISTERED",
        message: "NES.001.001",
        note: "票据已完成出票登记，等待提示承兑。",
      },
      {
        key: "applied",
        tone: "current",
        role: "申请已受理",
        status: "已出票",
        circulation: "处理中",
        event: "ACCEPTANCE_APPLIED",
        message: "NES.002.001",
        connector: "受理",
        note: "票据被占用，等待承兑人签收；受理确认不代表承兑成功。",
      },
      {
        key: "accepted",
        tone: "current",
        role: "承兑签收成功",
        status: "已承兑",
        circulation: "待收票",
        event: "ACCEPTANCE_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "承兑人同意；若拒绝则恢复已出票/待收票。",
      },
    ],
    stateNote:
      "提示承兑成功的关键结果是把票据从“已出票/待收票”推进为“已承兑/待收票”；CIM.001.002 只是受理确认，最终结果以 CIM.004.002 为准。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.002.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已出票/待收票、出票人与登记不一致、包号/金额/子票区间不一致、承兑人信息缺失。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达承兑人：CIM.003.002 转发申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果。受理确认只代表申请进入处理，最终以第 7 步的 CIM.004.002 为准。",
        next: "下一步：NES.003.001 提示收票",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "承兑人与发起方为同一渠道时，只生成 NES.002.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟承兑人 CIM.004.002，票据停留已出票/处理中，等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes003Flow() {
  const total = 7;
  return {
    id: "NES.003",
    code: "NES.003.001",
    shortCode: "NES.003",
    label: "提示收票",
    status: "available",
    level: "进阶",
    summary:
      "出票人/持票人发起提示收票，票交所向收款人转发申请并下发票据详情；收款人签收后，票据持有人变更为收款人，票据进入已收票状态。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "COLLECTION",
    parties: [
      initiatorParty(
        "票据系统 · 出票人渠道",
        "机构 A / 渠道 100000",
        "发起 NES.003.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "收款人 · 交易对手机构",
        "虚拟机构 B / 收款人渠道",
        "接收收票转发与详情",
        "收款人",
      ),
    ],
    steps: [
      requestStep({
        id: "collection-request",
        total,
        code: "NES.003.001",
        name: "提示收票申请",
        title: "提交提示收票申请",
        summary:
          "出票人/持票人提交票据包号、子票区间、金额和收款人信息，申请收款人签收。",
        bullets: [
          "业务种类为 BC03 提示收票，票据必须已承兑。",
          "申请人必须为当前持票人，且出票人信息与出票登记一致。",
          "收款人由票据主档确定，签收后权属转移。",
        ],
        fields: [
          ["报文编号", "NES.003.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC03 提示收票"],
          ["票据状态", "已承兑 / 待收票"],
          ["申请人", "当前持票人（出票人）"],
          ["收款人", "票据主档中的收款人"],
          ["金额/区间", "与票据主档一致"],
        ],
      }),
      internalStep({
        id: "collection-apply",
        title: "受理收票申请并占用票据",
        summary:
          "票交所校验后把流通标志改为处理中，创建 COLLECTION 业务案例和提示收票记录。",
        chips: ["受理校验", "状态处理中", "收票记录", "业务案例"],
        bullets: [
          "校验票据状态、申请人、收款人和金额/区间。",
          "票据状态保持已承兑，流通标志改为处理中。",
          "创建 COLLECTION 业务案例和 COLLECTION_APPLIED 状态事件。",
        ],
        fields: [
          ["票据状态", "已承兑"],
          ["流通标志", "处理中"],
          ["状态事件", "COLLECTION_APPLIED"],
          ["业务案例", "COLLECTION"],
          ["当前步骤", "APPLICATION_ACCEPTED"],
          ["收票记录", "APPLIED"],
        ],
      }),
      receiptStep({
        id: "collection-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认提示收票申请已受理，最终收票结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“提示收票申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表收款人已签收。",
        ],
      }),
      forwardStep({
        id: "collection-forward",
        total,
        title: "向收款人转发提示收票",
        summary:
          "票交所把提示收票申请转发给收款人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.003.001 正文。",
          "目标为票据主档中的收款人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "collection-detail",
        total,
        title: "下发票据详细信息",
        summary:
          "向收款人展示票据状态、金额、到期日和当前持票人。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已承兑、流通标志为处理中。",
          "当前持票人仍为出票人，签收后才变更。",
        ],
      }),
      receiverResponseStep({
        id: "collection-response",
        total,
        title: "收款人签收或拒绝",
        summary:
          "收款人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意收票，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "collection-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向收款人确认应答已接收。",
        bullets: [
          "处理码 R0I000000。",
          "该确认不改变票据权属。",
        ],
      }),
      finalResultStep({
        id: "collection-result",
        total,
        title: "返回最终收票结果",
        summary:
          "成功时票据持有人变更为收款人；失败则恢复原票据状态。",
        bullets: [
          "SU00 成功 → 已收票，持票人变更为收款人。",
          "最终流通标志为可流通，或按不得转让标记为不可转让。",
          "SU01 拒绝 → 恢复已承兑/待收票，持票人不变。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "已收票 / 已承兑"],
          ["流通标志", "可流通 / 不可转让 / 待收票"],
          ["状态事件", "COLLECTION_ACCEPTED / COLLECTION_REJECTED"],
          ["持票人", "收款人 / 原持票人"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "提示收票前",
        status: "已承兑",
        circulation: "待收票",
        event: "ACCEPTANCE_ACCEPTED",
        message: "CIM.004.002",
        note: "承兑完成后，票据等待提示收票。",
      },
      {
        key: "applied",
        tone: "current",
        role: "收票申请已受理",
        status: "已承兑",
        circulation: "处理中",
        event: "COLLECTION_APPLIED",
        message: "NES.003.001",
        connector: "受理",
        note: "票据被占用，等待收款人签收。",
      },
      {
        key: "collected",
        tone: "current",
        role: "收款人签收成功",
        status: "已收票",
        circulation: "可流通",
        event: "COLLECTION_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "持票人变更为收款人；不得转让票据为不可转让。",
      },
    ],
    stateNote:
      "提示收票成功的关键结果是持票人从出票人切换为收款人；若票据标记不得转让，最终流通标志为不可转让。受理确认和收票转发都不改变权属，最终以 CIM.004.002 为准。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.003.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已承兑、申请人不是当前持票人、收款人缺失、金额或子票区间与主档不一致。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达收款人：CIM.003.002 转发收票申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果。签收成功后持票人变更为收款人。",
        next: "下一步：NES.006.001 背书转让（如收款人继续流转）",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "收款人与发起方为同一渠道时，只生成 NES.003.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟收款人 CIM.004.002，票据停留已承兑/处理中，等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes006Flow() {
  const total = 7;
  return {
    id: "NES.006",
    code: "NES.006.001",
    shortCode: "NES.006",
    label: "背书申请",
    status: "available",
    level: "进阶",
    summary:
      "背书人发起背书转让，票交所受理后向被背书人转发并下发票据详情；被背书人签收后票据权属转移。不得转让票据不能背书。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "ENDORSEMENT",
    parties: [
      initiatorParty(
        "票据系统 · 背书人渠道",
        "机构 A / 当前持票人渠道",
        "发起 NES.006.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "被背书人 · 交易对手机构",
        "虚拟机构 B / 受让方渠道",
        "接收背书转发与详情",
        "被背书人",
      ),
    ],
    steps: [
      requestStep({
        id: "endorsement-request",
        total,
        code: "NES.006.001",
        name: "背书转让申请",
        title: "提交背书转让申请",
        summary:
          "背书人提交票据包号、子票区间、金额和被背书人信息，申请转让票据。",
        bullets: [
          "业务种类为 BC07 背书转让，票据必须为已收票。",
          "背书人必须是当前持票人；票据不得冻结、止付或标记不得转让。",
          "子票区间必须在当前持有范围内，金额必须是标准金额整数倍。",
        ],
        fields: [
          ["报文编号", "NES.006.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC07 背书转让"],
          ["票据状态", "已收票"],
          ["流通标志", "可流通 / 处理中"],
          ["背书人", "当前持票人"],
          ["被背书人", "Endorsee 指定的受让方"],
          ["不得转让标记", "EM01 时禁止背书"],
        ],
      }),
      internalStep({
        id: "endorsement-apply",
        title: "受理背书申请并占用票据",
        summary:
          "票交所校验后背书状态保持已收票、流通标志改为处理中，创建 ENDORSEMENT 业务案例和背书记录。",
        chips: ["权属校验", "状态处理中", "背书记录", "业务案例"],
        bullets: [
          "校验当前持票人、被背书人、不得转让标记、冻结和止付状态。",
          "票据状态保持已收票，流通标志改为处理中，持票人暂不变更。",
          "创建 ENDORSEMENT 业务案例和 ENDORSEMENT_APPLIED 状态事件。",
        ],
        fields: [
          ["票据状态", "已收票"],
          ["流通标志", "处理中"],
          ["状态事件", "ENDORSEMENT_APPLIED"],
          ["业务案例", "ENDORSEMENT"],
          ["持票人", "背书人（签收前不变）"],
          ["背书记录", "APPLIED"],
        ],
      }),
      receiptStep({
        id: "endorsement-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认背书申请已受理，最终签收结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“背书申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表被背书人已签收。",
        ],
      }),
      forwardStep({
        id: "endorsement-forward",
        total,
        title: "向被背书人转发背书申请",
        summary:
          "票交所把背书申请正文转发给被背书人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.006.001 正文。",
          "目标为被背书人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "endorsement-detail",
        total,
        title: "下发票据详细信息",
        summary:
          "向被背书人展示票据状态、金额、到期日和当前持票人。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已收票、流通标志为处理中。",
          "当前持票人仍为背书人，签收后才变更。",
        ],
      }),
      receiverResponseStep({
        id: "endorsement-response",
        total,
        title: "被背书人签收或拒绝",
        summary:
          "被背书人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意签收，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "endorsement-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向被背书人确认应答已接收。",
        bullets: [
          "处理码 R0I000000。",
          "该确认不改变票据权属。",
        ],
      }),
      finalResultStep({
        id: "endorsement-result",
        total,
        title: "返回最终背书结果",
        summary:
          "成功时当前持票人变更为被背书人；失败则恢复原流通标志。",
        bullets: [
          "SU00 成功 → 已收票，持票人变更为被背书人。",
          "最终流通标志为可流通，或按不得转让标记为不可转让。",
          "SU01 拒绝 → 恢复原流通标志，持票人不变。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "已收票"],
          ["流通标志", "可流通 / 不可转让 / 原流通标志"],
          ["状态事件", "ENDORSEMENT_ACCEPTED / ENDORSEMENT_REJECTED"],
          ["持票人", "被背书人 / 背书人"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "背书前",
        status: "已收票",
        circulation: "可流通",
        event: "COLLECTION_ACCEPTED",
        message: "CIM.004.002",
        note: "票据已由收款人收票，可继续背书转让。",
      },
      {
        key: "applied",
        tone: "current",
        role: "背书申请已受理",
        status: "已收票",
        circulation: "处理中",
        event: "ENDORSEMENT_APPLIED",
        message: "NES.006.001",
        connector: "受理",
        note: "票据被占用，等待被背书人签收。",
      },
      {
        key: "endorsed",
        tone: "current",
        role: "被背书人签收成功",
        status: "已收票",
        circulation: "可流通",
        event: "ENDORSEMENT_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "持票人变更为被背书人；不得转让票据为不可转让。",
      },
    ],
    stateNote:
      "背书成功的关键结果是当前持票人变更为被背书人；不得转让标记 EM01 的票据不能背书。受理确认和转发都不改变权属，最终以 CIM.004.002 为准。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.006.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已收票、背书人不是当前持票人、票据已冻结/止付/不得转让、金额不是标准金额整数倍、子票区间超出持有范围。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达被背书人：CIM.003.002 转发背书申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果。签收成功后持票人变更为被背书人。",
        next: "下一步：NES.007.001 贴现申请",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "被背书人与背书人为同一渠道时，只生成 NES.006.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟被背书人 CIM.004.002，票据停留已收票/处理中，等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes007Flow() {
  const total = 9;
  return {
    id: "NES.007",
    code: "NES.007.001",
    shortCode: "NES.007",
    label: "贴现申请",
    status: "available",
    level: "进阶",
    summary:
      "贴现申请人发起买断式或回购式贴现，票交所向贴入人转发并下发票据详情；贴入人签收后票据权属转移，并生成 CAS.001.002 贴现结算结果。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "DISCOUNT",
    parties: [
      initiatorParty(
        "票据系统 · 贴现申请人",
        "机构 A / 当前持票人渠道",
        "发起 NES.007.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "贴入人 · 交易对手机构",
        "虚拟机构 B / 资金提供方",
        "接收贴现转发与清算",
        "贴入人",
      ),
    ],
    steps: [
      requestStep({
        id: "discount-request",
        total,
        code: "NES.007.001",
        name: "贴现申请",
        title: "提交贴现申请",
        summary:
          "贴现申请人提交票据包号、子票区间、贴现利率/利息/实付金额和贴入人信息。",
        bullets: [
          "业务种类为 BC08 买断式贴现或 BC09 回购式贴现。",
          "票据必须为已收票 / 可流通，申请人为当前持票人，且贴入人不能与申请人相同。",
          "回购式贴现必须填写赎回开放日和赎回截止日，并满足日期顺序。",
        ],
        fields: [
          ["报文编号", "NES.007.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC08 买断式 / BC09 回购式"],
          ["票据状态", "已收票 / 可流通"],
          ["申请人", "当前持票人"],
          ["贴入人", "贴现资金提供方"],
          ["贴现定价", "利率、利息、实付金额"],
          ["回购式日期", "申请日 < 赎回开放日 ≤ 截止日 < 到期日"],
        ],
      }),
      internalStep({
        id: "discount-apply",
        title: "受理贴现申请并占用票据",
        summary:
          "票交所校验后把流通标志改为处理中，创建 DISCOUNT 业务案例和贴现记录。",
        chips: ["贴现校验", "状态处理中", "贴现记录", "业务案例"],
        bullets: [
          "校验票据状态、当前持票人、贴入人、不得转让、冻结/止付和定价。",
          "票据状态保持已收票，流通标志改为处理中，持票人暂不变更。",
          "创建 DISCOUNT 业务案例、贴现记录和 DISCOUNT_APPLIED 状态事件。",
        ],
        fields: [
          ["票据状态", "已收票"],
          ["流通标志", "处理中"],
          ["状态事件", "DISCOUNT_APPLIED"],
          ["业务案例", "DISCOUNT"],
          ["贴现记录", "APPLIED"],
          ["持票人", "贴现申请人（签收前不变）"],
        ],
      }),
      receiptStep({
        id: "discount-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认贴现申请已受理，最终签收和清算结果以第 7、8 步为准。",
        bullets: [
          "处理码 R0I000000，说明为“贴现申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表贴入人已签收，也不代表资金已清算。",
        ],
      }),
      forwardStep({
        id: "discount-forward",
        total,
        title: "向贴入人转发贴现申请",
        summary:
          "票交所把贴现申请正文转发给贴入人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.007.001 正文。",
          "目标为贴入人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "discount-detail",
        total,
        title: "下发票据详细信息",
        summary:
          "向贴入人展示票据状态、金额、到期日、当前持票人和风险限制。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已收票、流通标志为处理中。",
          "当前持票人仍为贴现申请人，签收后才变更。",
        ],
      }),
      receiverResponseStep({
        id: "discount-response",
        total,
        title: "贴入人签收或拒绝",
        summary:
          "贴入人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意贴现，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，也不生成后续清算通知。",
        ],
      }),
      receiverAckStep({
        id: "discount-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向贴入人确认应答已接收。",
        bullets: [
          "处理码 R0I000000。",
          "该确认不改变票据权属。",
        ],
      }),
      finalResultStep({
        id: "discount-result",
        total,
        title: "返回最终贴现结果",
        summary:
          "成功时持票人变更为贴入人并形成 ACTIVE 贴现记录；失败则恢复原票据状态。",
        bullets: [
          "SU00 成功 → 持票人变更为贴入人，贴现状态 ACTIVE。",
          "BC08 买断式最终流通标志为可流通或不可转让。",
          "BC09 回购式最终流通标志为待赎回。",
          "SU01 拒绝 → 恢复原票据状态，贴现记录 REJECTED。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "已收票"],
          ["流通标志", "待赎回 / 可流通 / 不可转让 / 原流通标志"],
          ["状态事件", "DISCOUNT_ACCEPTED / DISCOUNT_REJECTED"],
          ["贴现状态", "ACTIVE / REJECTED"],
          ["持票人", "贴入人 / 贴现申请人"],
        ],
      }),
      settlementStep({
        id: "discount-settlement-a",
        total,
        messageNumber: 8,
        to: "initiator",
        title: "返回贴现结算结果",
        summary:
          "模拟清算成功 R20，贴现状态变为 ACTIVE，资金结算完成。",
        bullets: [
          "CAS.001.002 表示贴现资金清算成功，不是票据到期结清。",
          "买断式与回购式都先生成发起方清算通知。",
          "清算流水号、结算金额和清算结果写入贴现记录。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 贴现申请人"],
          ["清算结果", "R20 成功"],
          ["清算流水号", "本次贴现清算流水"],
          ["结算金额", "贴现实付金额"],
          ["贴现状态", "ACTIVE"],
          ["结算状态", "SUCCEEDED"],
        ],
      }),
      settlementStep({
        id: "discount-settlement-b",
        total,
        messageNumber: 9,
        to: "receiver",
        title: "向贴入人发送结算结果",
        summary:
          "贴入人作为资金方收到同一清算结果；同机构分支不重复发送。",
        bullets: [
          "第二条 CAS.001.002 面向贴入人渠道。",
          "内部虚拟机构只保留报文留痕，不创建 HTTP Outbox。",
          "两条通知引用同一清算流水号。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 贴入人"],
          ["清算结果", "R20 成功"],
          ["清算流水号", "与发起方通知相同"],
          ["结算金额", "贴现实付金额"],
          ["发送状态", "外部渠道待发送；内部虚拟机构已处理"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "贴现前",
        status: "已收票",
        circulation: "可流通",
        event: "ENDORSEMENT_ACCEPTED",
        message: "CIM.004.002",
        note: "票据处于可流通状态，可以发起贴现。",
      },
      {
        key: "applied",
        tone: "current",
        role: "贴现申请已受理",
        status: "已收票",
        circulation: "处理中",
        event: "DISCOUNT_APPLIED",
        message: "NES.007.001",
        connector: "受理",
        note: "票据被占用，等待贴入人签收和资金清算。",
      },
      {
        key: "discounted",
        tone: "current",
        role: "贴入人签收并清算",
        status: "已收票",
        circulation: "待赎回 / 可流通 / 不可转让",
        event: "DISCOUNT_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "持票人变更为贴入人；BC09 为待赎回，BC08 为可流通/不可转让。",      },
    ],
    stateNote:
      "贴现成功的关键结果是持票人变更为贴入人并形成 ACTIVE 贴现记录；CAS.001.002 表示资金清算成功，不改变票据到期日。买断式最终为可流通/不可转让，回购式最终为待赎回。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.007.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已收票/可流通、申请人不是当前持票人、申请人与贴入人相同、不得转让/冻结/止付、定价不合法、回购式日期顺序错误。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达贴入人，并在签收后生成两条 CAS.001.002 清算通知（发起方、贴入人）。同机构分支只生成 4 条报文，不生成虚拟应答和清算通知。",
        next: "下一步：NES.011.001 提示付款（买断式）或 NES.008.001 回购赎回（回购式）",
      },
    },
    extraRules: [
      {
        title: "买断式与回购式",
        badge: "BC08 / BC09",
        text: "BC08 买断式贴现最终流通标志为可流通或不可转让；BC09 回购式贴现最终为待赎回，后续由 NES.008.001 处理回购赎回。两条 CAS.001.002 只表示资金清算，不改变票据到期日。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes011Flow() {
  const total = 9;
  return {
    id: "NES.011",
    code: "NES.011.001",
    shortCode: "NES.011",
    label: "提前/期后提示付款",
    status: "available",
    level: "进阶",
    summary:
      "提前提示付款由持票人在到期日前提交 NES.011.001；期后提示付款在到期被拒付后再次提交 NES.011.001。两者都走申请、受理、转发、应答和清算链路。到期自动提示付款没有申请报文，见“到期提示付款”流程。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "PROMPT_PAYMENT",
    parties: [
      initiatorParty(
        "票据系统 · 持票人渠道",
        "机构 A / 当前持票人渠道",
        "发起 NES.011.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "承兑人 · 付款责任方",
        "虚拟机构 B / 承兑人渠道",
        "接收付款转发与清算",
        "承兑人",
      ),
    ],
    steps: [
      requestStep({
        id: "payment-request",
        total,
        code: "NES.011.001",
        name: "提示付款申请",
        title: "提交提前/期后提示付款申请",
        summary:
          "持票人提交票据包号、完整子票区间、票面金额、结算方式和收款账户信息，申请承兑人付款。",
        bullets: [
          "业务种类为 BC13 提示付款；申请人必须是当前持票人。",
          "提前提示付款要求已收票且未质押；期后提示付款要求票据已到期或被拒付。",
          "只支持 DVP / ST01 / CT01 全额清算，金额和子票区间必须等于整包。",
        ],
        fields: [
          ["报文编号", "NES.011.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC13 提示付款"],
          ["票据状态", "已收票 / 已到期"],
          ["流通标志", "可流通 / 不可转让 / 托收在途"],
          ["申请人", "当前持票人"],
          ["结算方式", "ST01 DVP；CT01 全额清算"],
          ["金额/区间", "必须等于整包票面金额和完整子票区间"],
        ],
      }),
      internalStep({
        id: "payment-apply",
        title: "受理付款申请并占用票据",
        summary:
          "票交所校验后把流通标志改为处理中，创建 PROMPT_PAYMENT 业务案例和付款记录，但暂不结清票据。",
        chips: ["付款校验", "状态处理中", "付款记录", "业务案例"],
        bullets: [
          "校验持票人、票据状态、冻结/止付、整包金额和完整子票区间。",
          "票据状态保持原状态，流通标志改为处理中，票据暂不结清。",
          "创建 PROMPT_PAYMENT 业务案例、付款记录和 PROMPT_PAYMENT_APPLIED 状态事件。",
        ],
        fields: [
          ["票据状态", "已收票 / 已到期"],
          ["流通标志", "处理中"],
          ["状态事件", "PROMPT_PAYMENT_APPLIED"],
          ["业务案例", "PROMPT_PAYMENT"],
          ["付款记录", "APPLIED"],
          ["结清标志", "未结清（等待清算结果）"],
        ],
      }),
      receiptStep({
        id: "payment-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认提示付款申请已受理，最终付款和结清结果以第 7、8 步为准。",
        bullets: [
          "处理码 R0I000000，说明为“提示付款申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表承兑人已付款，也不代表清算成功。",
        ],
      }),
      forwardStep({
        id: "payment-forward",
        total,
        title: "向承兑人转发提示付款",
        summary:
          "票交所把提示付款申请转发给承兑人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.011.001 正文。",
          "目标为票据主档中的承兑人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "payment-detail",
        total,
        title: "下发票据详细信息",
        summary:
          "向承兑人展示票据状态、金额、到期日、当前持票人和付款账户信息。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已收票或已到期、流通标志为处理中。",
          "当前持票人仍为提示付款申请人。",
        ],
      }),
      receiverResponseStep({
        id: "payment-response",
        total,
        title: "承兑人签收或拒绝",
        summary:
          "承兑人返回付款应答；虚拟机构 B 可自动同意，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意付款，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "拒绝付款会恢复票据状态并触发拒付追索。",
        ],
      }),
      receiverAckStep({
        id: "payment-response-ack",
        total,
        title: "确认应答报文已接收",
        summary: "票交所向承兑人确认其付款应答已接收。",
        bullets: [
          "处理码 R0I000000。",
          "该确认不代表清算成功。",
        ],
      }),
      finalResultStep({
        id: "payment-result",
        total,
        title: "返回最终付款结果",
        summary:
          "承兑人同意后进入 DVP 清算；拒绝则恢复票据并形成拒付追索。",
        bullets: [
          "SU00 同意 → 进入清算，票据仍为处理中。",
          "SU01 拒绝 → 恢复原票据状态，触发拒付追索。",
          "最终结清以第 8 步 CAS.001.002 清算结果为准。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 同意 / SU01 拒绝"],
          ["票据状态", "处理中 / 恢复原状态"],
          ["付款状态", "ACCEPTED / REJECTED"],
          ["业务案例", "COMPLETED / REJECTED"],
        ],
      }),
      settlementStep({
        id: "payment-settlement",
        total,
        messageNumber: 8,
        to: "initiator",
        title: "向持票人发送 DVP 清算结果",
        summary:
          "清算成功 R20，票据状态推进为已结清/已结束；失败 R21 恢复票据并生成票据信息变更通知（拒付场景）。",
        bullets: [
          "CAS.001.002 是提示付款的最终资金清算结果，通知持票人（收款方）。",
          "成功：票据已结清/已结束，结清标志置位。",
          "失败：恢复已到期/托收在途，并生成 CIM.019.001 票据信息变更通知（拒付场景）。",
          "清算排队时改发 CAS.002.002，票据保持处理中。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 持票人"],
          ["清算结果", "R20 成功 / R21 失败"],
          ["清算流水号", "本次 DVP 清算流水"],
          ["结算金额", "整包票面金额"],
          ["票据状态", "已结清/已结束 或 已到期/托收在途"],
          ["结清标志", "成功时置为已结清"],
        ],
      }),
      settlementStep({
        id: "payment-settlement-payer",
        total,
        messageNumber: 9,
        to: "receiver",
        title: "向付款责任方发送清算结果",
        summary:
          "CAS.001.002 同步通知承兑人/付款责任方清算成功或失败。",
        bullets: [
          "规范要求通用结算结果通知付款方和收款方。",
          "付款责任方据此确认扣款/清算结果。",
          "当前模拟器只生成一条 CAS.001.002 到机构 A，页面按规范展示双方通知。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 承兑人/付款责任方"],
          ["清算结果", "R20 成功 / R21 失败"],
          ["清算流水号", "与持票人通知相同"],
          ["结算金额", "整包票面金额"],
          ["付款方", "承兑人 / 付款责任方"],
          ["业务含义", "通知付款责任方清算结果"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "提示付款前",
        status: "已收票",
        circulation: "可流通",
        event: "DISCOUNT_ACCEPTED",
        message: "CIM.004.002",
        note: "票据处于可提示付款状态；到期后从已到期/托收在途开始。",
      },
      {
        key: "applied",
        tone: "current",
        role: "付款申请已受理",
        status: "已收票",
        circulation: "处理中",
        event: "PROMPT_PAYMENT_APPLIED",
        message: "NES.011.001",
        connector: "受理",
        note: "票据被占用，等待承兑人应答和 DVP 清算。",
      },
      {
        key: "settled",
        tone: "current",
        role: "DVP 清算成功",
        status: "已结清",
        circulation: "已结束",
        event: "PAYMENT_CLEARING_SUCCEEDED",
        message: "CAS.001.002",
        connector: "清算",
        note: "票据结清；清算失败则恢复票据并形成追索。",
      },
    ],
    stateNote:
      "本流程为提前/期后手动申请：提前场景从已收票/可流通开始，期后场景从已到期/托收在途开始。成功以 DVP 清算结果为准；到期自动提示付款没有申请报文，见“到期提示付款”流程。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.011.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：申请人不是当前持票人、票据状态不允许、冻结/止付、金额不等于整包、子票区间不是完整区间、已有在途付款、结算方式不是 ST01/CT01。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程由持票人提交 NES.011.001，只覆盖提前提示付款和期后提示付款；票交所触达承兑人并向持票人和付款责任方发送 CAS.001.002 清算结果。到期自动提示付款没有申请报文，见“到期提示付款”流程。同机构分支只生成 4 条报文，票据保持处理中，等待人工应答。",
        next: "相关场景：到期提示付款（自动发起，无 NES.011.001）",
      },
    },
    extraRules: [
      {
        title: "清算分支",
        badge: "R20 / SF02 / R21",
        text: "成功 R20 → 已结清/已结束；排队 SF02 → CAS.002.002，票据保持处理中；失败 R21 → 恢复已到期/托收在途，并生成 CIM.019.001 票据信息变更通知（拒付场景）。规范要求 CAS.001.002 通知付款方和收款方；当前模拟器只生成一条到机构 A，页面按规范展示双方通知。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes011AutoFlow() {
  const total = 7;
  return {
    id: "NES.011-AUTO",
    code: "NES.011 · 自动",
    shortCode: "NES.011 自动",
    label: "到期提示付款",
    status: "available",
    level: "进阶",
    summary:
      "票据到期日当天，票交所根据持票人授权在 10:00 自动发起提示付款，不产生 NES.011.001 申请报文；票交所向持票人发送通知、向承兑人转发，承兑人应答后完成确认和清算。主链展示 7 条报文，商票/供应链平台的扣款确认和相关当事人通知见规则区。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "PROMPT_PAYMENT",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "持",
        role: "持票人 · 通知接收方",
        name: "持票人 / 票据系统",
        sub: "接收自动发起通知和清算结果",
        tag: "非报文发起方",
        shortName: "持票人",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票据模拟器 · 自动发起",
        sub: "到期扫描 · 自动发起 · 转发 · 清算",
        tag: "到期日 10:00 自动发起",
      },
      receiverParty(
        "承兑人 · 付款责任方",
        "虚拟机构 B / 承兑人渠道",
        "接收转发与应答",
        "承兑人",
      ),
    ],
    steps: [
      internalStep({
        id: "maturity-auto-initiate",
        title: "日初准备并在 10:00 自动发起",
        summary:
          "票交所日初生成到期提示付款文件并下发承兑人渠道，10:00 根据持票人授权自动发起提示付款；不产生提示付款申请报文。",
        chips: ["日初文件", "到期扫描", "整包校验", "自动发起"],
        bullets: [
          "日初生成文件并下发承兑人业务办理渠道。",
          "触发时点：到期日 10:00（遇非营业日顺延）。",
          "触发条件：已至到期日、尚未结清；金额和子票区间为整包。",
          "没有 NES.011.001 申请报文；自动发起结果通过 CIM.018.001 通知持票人。",
          "冻结/止付、未付款确认等场景仍按承兑人应答处理。",
        ],
        fields: [
          ["日初文件", "下发承兑人业务办理渠道"],
          ["触发方式", "票交所自动发起"],
          ["触发时点", "到期日 10:00"],
          ["申请报文", "无 NES.011.001"],
          ["票据状态", "已到期 / 托收在途"],
          ["金额/区间", "整包票面金额和完整子票区间"],
          ["结算方式", "ST01 DVP / 线上清算"],
        ],
      }),
      msgStep({
        id: "maturity-notice-holder",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "CIM.018.001",
        messageName: "通用业务通知",
        messageNumber: 1,
        total,
        title: "通知持票人已发起提示付款",
        summary:
          "票交所向持票人发送通用业务通知，告知到期提示付款已自动发起。",
        bullets: [
          "本场景没有 NES.011.001；通知报文是持票人获知自动发起的入口。",
          "通知内容包含票据包号、金额和提示付款状态。",
          "CIM.018.001 是通用业务通知，不是业务申请。",
        ],
        fields: [
          ["报文编号", "CIM.018.001"],
          ["方向", "下行 · 票交所 → 持票人"],
          ["报文用途", "通用业务通知"],
          ["通知内容", "到期提示付款已自动发起"],
          ["关联信息", "票据包号、金额、子票区间"],
          ["申请报文", "无（票交所内部发起）"],
        ],
      }),
      forwardStep({
        id: "maturity-forward",
        total,
        messageNumber: 2,
        title: "向承兑人转发到期提示付款",
        summary:
          "票交所向承兑人转发到期提示付款，并通知票据明细信息。",
        bullets: [
          "票交所向承兑人转发到期提示付款，并通知票据明细信息。",
          "承兑人应在当日日终前应答。",
          "商票/供应链平台场景还会触发资金清算行扣款确认。",
        ],
        fields: [
          ["报文编号", "CIM.003.002"],
          ["方向", "下行 · 票交所 → 承兑人"],
          ["转发内容", "到期提示付款（自动发起）"],
          ["票据明细", "随转发/通知提供"],
          ["目标机构", "承兑人渠道"],
          ["应答要求", "当日日终前"],
        ],
      }),
      receiverResponseStep({
        id: "maturity-response",
        total,
        messageNumber: 3,
        title: "承兑人应答同意或拒绝",
        summary:
          "承兑人同意付款或拒绝；拒绝需说明理由；日终未应答视同拒付。",
        bullets: [
          "SgnUpMk=SU00 同意付款，SU01 拒绝。",
          "拒绝需说明拒付理由；日终未应答视同拒付。",
          "同意后进入清算；拒绝/超时转拒付并恢复票据。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "上行 · 承兑人 → 票交所"],
          ["应答结果", "SU00 同意 / SU01 拒绝"],
          ["拒绝理由", "拒绝时必填"],
          ["超时处理", "当日日终视同拒付"],
          ["后续", "同意进入清算；拒绝转拒付"],
        ],
      }),
      receiverAckStep({
        id: "maturity-response-ack",
        total,
        messageNumber: 4,
        title: "确认应答已接收",
        summary: "票交所向承兑人确认其应答报文已接收。",
        bullets: [
          "处理码 R0I000000。",
          "确认应答已接收，不代表票据已结清。",
        ],
      }),
      finalResultStep({
        id: "maturity-result",
        total,
        messageNumber: 5,
        title: "向持票人返回承兑结果",
        summary:
          "票交所把承兑人应答结果通知持票人；同意进入清算，拒绝转拒付/追索。",
        bullets: [
          "SU00 同意 → 进入清算，票据保持处理中。",
          "SU01 拒绝 → 恢复已到期/托收在途，进入拒付/追索。",
          "最终以清算结果通知为准。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 持票人"],
          ["最终结果", "SU00 同意 / SU01 拒绝"],
          ["票据状态", "处理中 / 已到期"],
          ["后续", "清算 / 拒付"],
          ["申请报文", "无（到期自动发起）"],
        ],
      }),
      settlementStep({
        id: "maturity-clearing-holder",
        total,
        messageNumber: 6,
        to: "initiator",
        title: "向持票人发送资金清算结果",
        summary:
          "票交所通过 CAS.001.002 通知持票人清算成功或失败；成功结清，失败恢复票据并进入拒付/追索。",
        bullets: [
          "清算成功 → 已结清/已结束。",
          "清算失败 → 恢复已到期/托收在途，并触发 CIM.019.001。",
          "CAS.001.002 是持票人看到的最终资金清算结果。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 持票人"],
          ["清算结果", "R20 成功 / R21 失败"],
          ["票据状态", "已结清/已结束 或 已到期/托收在途"],
          ["结清标志", "成功时置为已结清"],
          ["后续", "期后提示付款 / 追索（失败）"],
        ],
      }),
      settlementStep({
        id: "maturity-clearing-acceptor",
        total,
        messageNumber: 7,
        to: "receiver",
        title: "向付款责任方发送资金清算结果",
        summary:
          "CAS.001.002 同步通知承兑人/付款责任方清算成功或失败。",
        bullets: [
          "规范要求通用结算结果通知付款方和收款方。",
          "付款责任方据此确认扣款/清算结果。",
          "供应链平台扣款确认分支不在本次模拟器范围内。",
        ],
        fields: [
          ["报文编号", "CAS.001.002"],
          ["方向", "下行 · 票交所 → 承兑人/付款责任方"],
          ["清算结果", "R20 成功 / R21 失败"],
          ["清算流水号", "与持票人通知相同"],
          ["结算金额", "整包票面金额"],
          ["付款方", "承兑人 / 付款责任方"],
        ],
      }),
    ],
    groups: [
      {
        id: "maturity-response-required",
        tone: "conditional",
        label: "仅到期日需应答票据（商票、风险票据）",
        note: "银票/财票跳过本组，直接变更票据状态",
        startStepId: "maturity-notice-holder",
        endStepId: "maturity-result",
      },
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "到期前 / 到期日初",
        status: "已到期",
        circulation: "托收在途",
        event: "BILL_DUE",
        message: "票交所日初任务",
        note: "票据已至到期日但尚未结清；票交所准备在 10:00 自动发起。",
      },
      {
        key: "applied",
        tone: "current",
        role: "自动发起提示付款",
        status: "已到期",
        circulation: "处理中",
        event: "MATURITY_PROMPT_INITIATED",
        message: "CIM.018.001",
        connector: "自动发起",
        note: "没有 NES.011.001；持票人通过通知获知自动发起。",
      },
      {
        key: "settled",
        tone: "current",
        role: "清算成功",
        status: "已结清",
        circulation: "已结束",
        event: "PAYMENT_CLEARING_SUCCEEDED",
        message: "CAS.001.002",
        connector: "清算",
        note: "清算成功结清；拒绝/失败恢复已到期/托收在途。",
      },
    ],
    stateNote:
      "到期提示付款的核心差异是票交所自动发起，没有 NES.011.001；提前/期后提示付款才由持票人提交申请。到期自动提示付款失败后，持票人可发起期后提示付款或追索。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "拒付 / 失败分支",
        chain: [
          "承兑人拒绝 / 日终未应答",
          "票据恢复已到期/托收在途",
          "CIM.019.001 通用票据信息变更通知",
          "持票人发起期后提示付款或追索",
        ],
        examples:
          "常见原因：承兑人拒绝、冻结/止付、资金不足、供应链平台扣款确认失败、日终未应答。",
      },
      boundary: {
        title: "自动发起边界",
        text: "到期提示付款由票交所根据持票人授权在到期日 10:00 自动发起，不存在 NES.011.001 申请报文；提前/期后提示付款才由持票人提交 NES.011.001。商票/供应链平台另有资金清算行扣款确认，相关当事人拒付通知不在三方主链中展示。当前模拟器每天 10:00 自动扫描到期票据执行本链路，日终 PROMPT_PAYMENT_BATCH 也会重跑；重复执行由业务案例幂等键保护。",
        next: "拒付后：期后提示付款或追索",
      },
    },
    extraRules: [
      {
        title: "商票 / 供应链平台扣款确认",
        badge: "资金清算行",
        text: "承兑人通过供应链平台应答同意后，票交所向承兑人资金清算行发送扣款确认申请；资金清算行应答并确认后完成清算。清算成功或失败后，票交所通过 CAS.001.002 通知持票人和付款责任方。未登记冻结/止付的银票和财票，票交所按承兑人授权处理为应答同意并按批量清算完成；银票/财票跳过“到期日需应答票据”分组，直接变更票据状态。",
        tone: "extra",
      },
      {
        title: "拒付与相关当事人",
        badge: "CIM.019.001",
        text: "承兑人拒绝或日终未应答，票交所按拒付处理，并向相关当事人下发 CIM.019.001 通用票据信息变更通知；持票人可发起期后提示付款或追索。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes004Flow() {
  const total = 7;
  return {
    id: "NES.004",
    code: "NES.004.001",
    shortCode: "NES.004",
    label: "保证申请",
    status: "available",
    level: "进阶",
    summary:
      "被保证人发起保证申请，票交所受理后向保证人转发申请并下发票据详情；保证人签收后保证关系生效。保证本身不改变票据状态和持票人；承兑保证成功时票交所还会向出票人发送 CIM.019.001（AR05）。",
    messageCount: total,
    partyCount: 4,
    stateChangeCount: 2,
    businessCase: "GUARANTEE",
    parties: [
      initiatorParty(
        "票据系统 · 被保证人渠道",
        "出票人 / 承兑人 / 背书人",
        "发起 NES.004.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "保证人 · 交易对手机构",
        "虚拟机构 B / 保证人渠道",
        "接收保证申请与详情",
        "保证人",
      ),
      {
        key: "drawer",
        tone: "receiver",
        glyph: "出",
        role: "出票人（条件参与方）",
        name: "出票人 · 通知接收方",
        sub: "仅在承兑保证成功时接收 CIM.019",
        tag: "仅承兑保证",
        shortName: "出票人",
      },
    ],
    steps: [
      requestStep({
        id: "guarantee-request",
        total,
        code: "NES.004.001",
        name: "保证申请",
        title: "提交保证申请",
        summary:
          "被保证人提交保证类型、保证人、票据包号、金额和子票区间，申请建立保证关系。",
        bullets: [
          "业务种类为 BC04 保证申请。",
          "票据状态可为已出票、已承兑或已收票，流通标志为待收票或可流通。",
          "保证人由报文指定，保证人不因保证变成持票人。",
        ],
        fields: [
          ["报文编号", "NES.004.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC04 保证申请"],
          ["票据状态", "已出票 / 已承兑 / 已收票"],
          ["流通标志", "待收票 / 可流通"],
          ["保证人", "报文指定的保证人渠道"],
          ["金额/区间", "与票据主档一致"],
        ],
      }),
      internalStep({
        id: "guarantee-apply",
        title: "受理保证并登记保证关系",
        summary:
          "票交所校验后把流通标志改为处理中，创建 GUARANTEE 业务案例和保证记录。",
        chips: ["受理校验", "状态处理中", "保证记录", "业务案例"],
        bullets: [
          "校验票据状态、申请人、保证人、金额和子票区间。",
          "票据状态保持原值，流通标志改为处理中。",
          "保证记录状态为 APPLIED，等待保证人签收。",
        ],
        fields: [
          ["票据状态", "保持原状态"],
          ["流通标志", "处理中"],
          ["状态事件", "GUARANTEE_APPLIED"],
          ["业务案例", "GUARANTEE"],
          ["保证记录", "APPLIED"],
        ],
      }),
      receiptStep({
        id: "guarantee-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认保证申请已受理；最终保证结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“保证申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表保证人已签收。",
        ],
      }),
      forwardStep({
        id: "guarantee-forward",
        total,
        title: "向保证人转发保证申请",
        summary: "票交所把保证申请转发给保证人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.004.001 正文。",
          "目标为保证人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "guarantee-detail",
        total,
        title: "下发票据详细信息",
        summary: "向保证人展示票据状态、金额、到期日和当前持票人。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为原状态、流通标志为处理中。",
          "当前持票人不因保证申请改变。",
        ],
      }),
      receiverResponseStep({
        id: "guarantee-response",
        total,
        title: "保证人签收或拒绝",
        summary:
          "保证人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意保证，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "guarantee-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向保证人确认应答已接收。",
        bullets: ["处理码 R0I000000。", "该确认不改变票据状态和保证关系。"],
      }),
      finalResultStep({
        id: "guarantee-result",
        total,
        title: "返回最终保证结果",
        summary:
          "同意时保证关系生效，票据恢复到申请前状态；拒绝时恢复原状态且不保留保证记录。",
        bullets: [
          "SU00 → GUARANTEE_ACCEPTED，保证记录 ACTIVE。",
          "SU01 → GUARANTEE_REJECTED，票据恢复原状态。",
          "保证不改变持票人。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "恢复申请前状态"],
          ["流通标志", "恢复申请前标志"],
          ["状态事件", "GUARANTEE_ACCEPTED / GUARANTEE_REJECTED"],
          ["保证记录", "ACTIVE / REJECTED"],
        ],
      }),
      {
        id: "guarantee-acceptance-notice",
        kind: "message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "drawer",
        messageCode: "CIM.019.001",
        messageName: "票据信息变更通知",
        badge: "条件报文 · 承兑保证",
        title: "通知出票人承兑保证结果",
        summary:
          "仅当被保证人为票据承兑人（承兑保证）且保证人签收成功时，票交所向出票人发送 CIM.019.001，变更理由为 AR05。",
        bullets: [
          "被保证人必须与票据承兑人的渠道和识别代码一致。",
          "票据必须处于已承兑/待收票，即提示承兑后、提示收票前。",
          "AR05 表示增加保证人；出票保证、背书保证和贴现保证不发送该报文。",
          "通知目标为出票人渠道，属于本流程的条件第四方。",
        ],
        fields: [
          ["报文编号", "CIM.019.001"],
          ["方向", "下行 · 票交所 → 出票人"],
          ["变更原因", "AR05 增加保证人"],
          ["票据状态", "已承兑 / 待收票"],
          ["目标机构", "出票人渠道"],
          ["触发条件", "承兑保证签收成功"],
        ],
      },
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "保证申请前",
        status: "已出票 / 已承兑 / 已收票",
        circulation: "待收票 / 可流通",
        event: "ISSUE_REGISTERED / ACCEPTANCE_ACCEPTED / COLLECTION_ACCEPTED",
        note: "票据处于可办理保证的状态，保证人尚未签收。",
      },
      {
        key: "applied",
        tone: "current",
        role: "保证申请已受理",
        status: "保持原状态",
        circulation: "处理中",
        event: "GUARANTEE_APPLIED",
        message: "NES.004.001",
        connector: "受理",
        note: "票据被占用，等待保证人签收。",
      },
      {
        key: "guaranteed",
        tone: "current",
        role: "保证人签收成功",
        status: "恢复原状态",
        circulation: "恢复原流通标志",
        event: "GUARANTEE_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "保证关系生效，持票人不变。",
      },
    ],
    stateNote:
      "保证成功的关键结果是保证记录 ACTIVE 和 GUARANTEE_ACCEPTED 事件；票据状态、流通标志和持票人都恢复到申请前，保证人不因保证成为持票人。承兑保证成功时还会额外向出票人发送一条 AR05 的 CIM.019.001。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.004.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据状态或流通标志不允许保证、保证人缺失、金额或子票区间与主档不一致；承兑保证还要求被保证人为承兑人且票据处于已承兑/待收票。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程基础触达保证人：CIM.003.002 转发保证申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果；承兑保证成功时额外触达出票人，发送 CIM.019.001（AR05）。保证人不取得票据权属。",
        next: "下一步：NES.009.001 质押申请或 NES.006.001 背书转让",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "保证人与发起方为同一渠道时，只生成 NES.004.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟保证人 CIM.004.002，票据停留处理中等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes009Flow() {
  const total = 7;
  return {
    id: "NES.009",
    code: "NES.009.001",
    shortCode: "NES.009",
    label: "质押申请",
    status: "available",
    level: "进阶",
    summary:
      "持票人作为出质人发起质押申请，票交所向质权人转发申请并下发票据详情；质权人签收后票据进入已质押状态，持票人仍为出质人。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 2,
    businessCase: "PLEDGE",
    parties: [
      initiatorParty(
        "票据系统 · 出质人渠道",
        "当前持票人 / 机构或企业",
        "发起 NES.009.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "质权人 · 交易对手机构",
        "虚拟机构 B / 质权人渠道",
        "接收质押申请与详情",
        "质权人",
      ),
    ],
    steps: [
      requestStep({
        id: "pledge-request",
        total,
        code: "NES.009.001",
        name: "质押申请",
        title: "提交质押申请",
        summary:
          "出质人提交质权人、质押金额、票据包号和子票区间，申请把票据质押给质权人。",
        bullets: [
          "业务种类为 BC11 质押申请。",
          "票据必须为已收票/可流通，且为可转让、非风险票据。",
          "申请人必须是当前持票人。",
        ],
        fields: [
          ["报文编号", "NES.009.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC11 质押申请"],
          ["票据状态", "已收票"],
          ["流通标志", "可流通"],
          ["质权人", "报文指定的质权人渠道"],
          ["金额/区间", "与票据主档一致"],
        ],
      }),
      internalStep({
        id: "pledge-apply",
        title: "受理质押并登记质押关系",
        summary:
          "票交所校验后把流通标志改为处理中，创建 PLEDGE 业务案例和质押记录。",
        chips: ["受理校验", "状态处理中", "质押记录", "业务案例"],
        bullets: [
          "校验票据状态、申请人、质权人、金额和子票区间。",
          "票据状态保持已收票，流通标志改为处理中。",
          "质押记录状态为 APPLIED，等待质权人签收。",
        ],
        fields: [
          ["票据状态", "已收票"],
          ["流通标志", "处理中"],
          ["状态事件", "PLEDGE_APPLIED"],
          ["业务案例", "PLEDGE"],
          ["质押记录", "APPLIED"],
        ],
      }),
      receiptStep({
        id: "pledge-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认质押申请已受理；最终质押结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“质押申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表质权人已签收。",
        ],
      }),
      forwardStep({
        id: "pledge-forward",
        total,
        title: "向质权人转发质押申请",
        summary: "票交所把质押申请转发给质权人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.009.001 正文。",
          "目标为质权人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "pledge-detail",
        total,
        title: "下发票据详细信息",
        summary: "向质权人展示票据状态、金额、到期日和当前持票人。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已收票、流通标志为处理中。",
          "当前持票人仍为出质人。",
        ],
      }),
      receiverResponseStep({
        id: "pledge-response",
        total,
        title: "质权人签收或拒绝",
        summary:
          "质权人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意质押，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "pledge-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向质权人确认应答已接收。",
        bullets: ["处理码 R0I000000。", "该确认不改变质押关系。"],
      }),
      finalResultStep({
        id: "pledge-result",
        total,
        title: "返回最终质押结果",
        summary:
          "同意时票据进入已质押状态；拒绝时恢复可流通且不保留质押记录。",
        bullets: [
          "SU00 → PLEDGE_ACCEPTED，票据已收票/已质押。",
          "SU01 → PLEDGE_REJECTED，恢复已收票/可流通。",
          "持票人始终为出质人。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "已收票"],
          ["流通标志", "已质押 / 可流通"],
          ["状态事件", "PLEDGE_ACCEPTED / PLEDGE_REJECTED"],
          ["质押记录", "ACTIVE / REJECTED"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "质押申请前",
        status: "已收票",
        circulation: "可流通",
        event: "COLLECTION_ACCEPTED",
        note: "持票人持有可流通票据，准备质押。",
      },
      {
        key: "applied",
        tone: "current",
        role: "质押申请已受理",
        status: "已收票",
        circulation: "处理中",
        event: "PLEDGE_APPLIED",
        message: "NES.009.001",
        connector: "受理",
        note: "票据被占用，等待质权人签收。",
      },
      {
        key: "pledged",
        tone: "current",
        role: "质权人签收成功",
        status: "已收票",
        circulation: "已质押",
        event: "PLEDGE_ACCEPTED",
        message: "CIM.004.002",
        connector: "签收",
        note: "持票人不变，票据进入已质押状态。",
      },
    ],
    stateNote:
      "质押成功的关键结果是流通标志变为已质押、质押记录 ACTIVE，持票人仍为出质人；质权人取得质权但不取得票据所有权。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.009.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已收票/可流通、存在不得转让标记、风险票据、质权人缺失或金额不一致。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达质权人：CIM.003.002 转发质押申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果；质权人取得质权，持票人不变。",
        next: "下一步：NES.010.001 质押解除",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "质权人与发起方为同一渠道时，只生成 NES.009.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟质权人 CIM.004.002，票据停留处理中等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes010Flow() {
  const total = 7;
  return {
    id: "NES.010",
    code: "NES.010.001",
    shortCode: "NES.010",
    label: "质押解除",
    status: "available",
    level: "进阶",
    summary:
      "质权人发起质押解除，票交所向出质人转发申请并下发票据详情；出质人签收后按解除金额恢复票据流通状态，全部解除时退出已质押。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 3,
    businessCase: "PLEDGE_RELEASE",
    parties: [
      initiatorParty(
        "票据系统 · 质权人渠道",
        "质权人 / 质押业务对手方",
        "发起 NES.010.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "出质人 · 当前持票人",
        "虚拟机构 B / 出质人渠道",
        "接收质押解除与详情",
        "出质人",
      ),
    ],
    steps: [
      requestStep({
        id: "pledge-release-request",
        total,
        code: "NES.010.001",
        name: "质押解除申请",
        title: "提交质押解除申请",
        summary:
          "质权人提交解除金额、票据包号和子票区间，申请解除全部或部分质押。",
        bullets: [
          "业务种类为 BC12 质押解除。",
          "票据必须为已收票/已质押，且存在有效质押记录。",
          "申请人必须为质权人，解除金额不得超过剩余质押金额。",
        ],
        fields: [
          ["报文编号", "NES.010.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC12 质押解除"],
          ["票据状态", "已收票"],
          ["流通标志", "已质押"],
          ["申请人", "质权人"],
          ["金额/区间", "与质押记录和票据主档一致"],
        ],
      }),
      internalStep({
        id: "pledge-release-apply",
        title: "受理解除并登记解除记录",
        summary:
          "票交所校验后把流通标志改为处理中，创建 PLEDGE_RELEASE 业务案例和解除记录。",
        chips: ["受理校验", "状态处理中", "解除记录", "业务案例"],
        bullets: [
          "校验质押记录、申请人、解除金额和子票区间。",
          "票据状态保持已收票，流通标志改为处理中。",
          "解除记录状态为 APPLIED，等待出质人签收。",
        ],
        fields: [
          ["票据状态", "已收票"],
          ["流通标志", "处理中"],
          ["状态事件", "PLEDGE_RELEASE_APPLIED"],
          ["业务案例", "PLEDGE_RELEASE"],
          ["解除记录", "APPLIED"],
        ],
      }),
      receiptStep({
        id: "pledge-release-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认质押解除申请已受理；最终结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“质押解除申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表出质人已签收。",
        ],
      }),
      forwardStep({
        id: "pledge-release-forward",
        total,
        title: "向出质人转发质押解除",
        summary: "票交所把质押解除申请转发给出质人渠道，供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.010.001 正文。",
          "目标为出质人渠道。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "pledge-release-detail",
        total,
        title: "下发票据详细信息",
        summary: "向出质人展示票据状态、金额、到期日和质押情况。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态为已收票、流通标志为处理中。",
          "当前持票人仍为出质人。",
        ],
      }),
      receiverResponseStep({
        id: "pledge-release-response",
        total,
        title: "出质人签收或拒绝",
        summary:
          "出质人返回签收结果；虚拟机构 B 可自动签收，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意解除，SU01 拒绝。",
          "虚拟机构 B 自动生成 CIM.004.002。",
          "同机构分支不生成此报文，票据停留处理中等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "pledge-release-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向出质人确认应答已接收。",
        bullets: ["处理码 R0I000000。", "该确认不改变质押解除结果。"],
      }),
      finalResultStep({
        id: "pledge-release-result",
        total,
        title: "返回最终质押解除结果",
        summary:
          "同意时按解除金额恢复流通状态；全部解除为可流通或托收在途，部分解除仍为已质押。",
        bullets: [
          "SU00 → PLEDGE_RELEASE_ACCEPTED。",
          "全部解除且未到期 → 恢复原流通标志；到期后 → 托收在途。",
          "部分解除 → 流通标志仍为已质押，剩余质押金额保留。",
          "SU01 → 恢复已质押。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "已收票"],
          ["流通标志", "可流通 / 托收在途 / 已质押"],
          ["状态事件", "PLEDGE_RELEASE_ACCEPTED / PLEDGE_RELEASE_REJECTED"],
          ["质押记录", "RELEASED / ACTIVE"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "质押解除前",
        status: "已收票",
        circulation: "已质押",
        event: "PLEDGE_ACCEPTED",
        note: "票据处于质押状态，持票人为出质人。",
      },
      {
        key: "applied",
        tone: "current",
        role: "解除申请已受理",
        status: "已收票",
        circulation: "处理中",
        event: "PLEDGE_RELEASE_APPLIED",
        message: "NES.010.001",
        connector: "受理",
        note: "票据被占用，等待出质人签收。",
      },
      {
        key: "released",
        tone: "current",
        role: "出质人签收成功",
        status: "已收票",
        circulation: "可流通 / 托收在途",
        event: "PLEDGE_RELEASE_ACCEPTED",
        message: "CIM.004.002",
        connector: "解除",
        note: "全部解除退出质押；部分解除仍为已质押。",
      },
    ],
    stateNote:
      "质押解除由质权人发起、出质人签收；全部解除后票据恢复流通，到期后解除则进入托收在途；部分解除只减少质押金额，流通标志仍为已质押。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.010.001 校验失败",
          "不改变票据状态",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据不是已收票/已质押、无有效质押记录、申请人不是质权人、解除金额超限或区间不一致。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达出质人：CIM.003.002 转发解除申请、CIM.025.001 下发详情、CIM.004.002 回传签收结果；质权人发起，出质人签收。",
        next: "下一步：NES.006.001 背书转让或 NES.011.001 提示付款",
      },
    },
    extraRules: [
      {
        title: "同机构分支",
        badge: "4 条报文",
        text: "出质人与发起方为同一渠道时，只生成 NES.010.001、CIM.001.002、CIM.003.002 和 CIM.025.001；不生成虚拟出质人 CIM.004.002，票据停留处理中等待人工签收。",
        tone: "extra",
      },
    ],
    note: FLOW_NOTE,
  };
}

function nes014Flow() {
  const total = 4;
  return {
    id: "NES.014",
    code: "NES.014.001",
    shortCode: "NES.014",
    label: "撤票申请",
    status: "available",
    level: "进阶",
    summary:
      "出票人在收款人签收前发起撤票，票交所校验后把票据置为已终止/已结束并返回 CIM.001 受理回执。出票已登记阶段撤票不通知出票人和承兑人，只有存在生效保证时才通知所有保证人；提示承兑已签收后撤票还要通知承兑人，并同样通知所有保证人。",
    messageCount: total,
    partyCount: 4,
    stateChangeCount: 1,
    businessCase: "BILL_WITHDRAW",
    parties: [
      initiatorParty(
        "票据系统 · 出票人渠道",
        "出票人 / 撤票申请人",
        "发起 NES.014.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "承兑人（条件参与方）",
        "仅提示承兑已签收后撤票时接收 CIM.019",
        "接收撤票结果通知",
        "仅已承兑撤票",
      ),
      {
        key: "guarantor",
        tone: "receiver",
        glyph: "保",
        role: "保证人（条件参与方）",
        name: "保证人 · 所有生效保证",
        sub: "存在生效保证时接收 CIM.019",
        tag: "仅做过保证",
        shortName: "保证人",
      },
    ],
    steps: [
      requestStep({
        id: "withdraw-request",
        total,
        code: "NES.014.001",
        name: "撤票申请",
        title: "提交撤票申请",
        summary:
          "出票人提交票据包号、子票区间和金额，申请撤销收款人尚未签收的票据。",
        bullets: [
          "业务种类为 BC19 撤票。",
          "票据状态可为已出票或已承兑，流通标志必须为待收票。",
          "申请人必须是出票人。",
          "已出票阶段可能已完成出票保证；已承兑阶段可能已完成承兑保证。",
        ],
        fields: [
          ["报文编号", "NES.014.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC19 撤票"],
          ["票据状态", "已出票 / 已承兑"],
          ["流通标志", "待收票"],
          ["申请人", "出票人"],
        ],
      }),
      internalStep({
        id: "withdraw-apply",
        title: "校验并区分撤票阶段",
        summary:
          "票交所校验申请人、状态、金额区间和冻结止付，并判断是出票已登记撤票还是提示承兑已签收撤票，同时确定通知对象。",
        chips: ["受理校验", "阶段判断", "通知对象", "状态变更"],
        bullets: [
          "出票已登记撤票：不通知出票人和承兑人；有生效保证时只通知所有保证人。",
          "提示承兑已签收撤票：通知承兑人；有生效保证时再通知所有保证人。",
          "出票人本人是申请人，不会收到 CIM.019 通知。",
        ],
        fields: [
          ["阶段一", "已出票 / 待收票"],
          ["阶段二", "已承兑 / 待收票"],
          ["通知理由", "AR02 未用退回"],
          ["通知对象", "承兑人（条件）+ 保证人（条件）"],
          ["终态", "已终止 / 已结束"],
        ],
      }),
      receiptStep({
        id: "withdraw-receipt",
        total,
        title: "返回受理回执",
        summary:
          "票交所向出票人返回 CIM.001.002 受理回执，撤票成功以该回执为最终结果。",
        bullets: [
          "处理码 R0I000000，说明为“撤票成功”。",
          "回执返回实际票据系统渠道，不发给承兑人或保证人。",
          "撤票没有转发、签收或 CIM.004 环节。",
        ],
      }),
      {
        id: "withdraw-acceptor-notice",
        kind: "message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "CIM.019.001",
        messageName: "票据信息变更通知",
        badge: "条件报文 · 提示承兑已签收",
        title: "通知承兑人撤票结果",
        summary:
          "仅当撤票前已完成提示承兑签收（票据状态为已承兑）时，票交所向承兑人发送 CIM.019.001，理由 AR02。",
        bullets: [
          "出票已登记阶段的撤票不发送该报文。",
          "通知理由 AR02（未用退回/撤票成功）。",
          "承兑人收到通知不代表其参与撤票审批。",
        ],
        fields: [
          ["报文编号", "CIM.019.001"],
          ["方向", "下行 · 票交所 → 承兑人"],
          ["变更原因", "AR02 未用退回"],
          ["触发条件", "撤票前票据状态为已承兑"],
          ["目标机构", "承兑人渠道"],
        ],
      },
      {
        id: "withdraw-guarantor-notice",
        kind: "message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "guarantor",
        messageCode: "CIM.019.001",
        messageName: "票据信息变更通知",
        badge: "条件报文 · 存在生效保证",
        title: "通知所有保证人撤票结果",
        summary:
          "票据存在生效保证（出票保证、承兑保证或其他保证）时，票交所向所有保证人发送 CIM.019.001，理由 AR02。",
        bullets: [
          "出票已登记阶段有保证：只发保证人通知，不发承兑人通知。",
          "提示承兑已签收且有保证：承兑人和所有保证人都通知。",
          "按保证人渠道去重，保证人数量决定报文条数。",
        ],
        fields: [
          ["报文编号", "CIM.019.001"],
          ["方向", "下行 · 票交所 → 保证人"],
          ["变更原因", "AR02 未用退回"],
          ["触发条件", "存在 ACTIVE 保证"],
          ["目标机构", "所有生效保证人渠道"],
        ],
      },
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "撤票前",
        status: "已出票 / 已承兑",
        circulation: "待收票",
        event: "ISSUE_REGISTERED / ACCEPTANCE_ACCEPTED",
        note: "收款人尚未签收，出票人可发起撤票；是否存在保证决定是否额外通知保证人。",
      },
      {
        key: "withdrawn",
        tone: "current",
        role: "撤票成功",
        status: "已终止",
        circulation: "已结束",
        event: "BILL_WITHDRAWN",
        message: "CIM.001.002",
        connector: "撤票",
        note: "票据终止，后续不能再收票、背书、贴现或提示付款；出票人不接收 CIM.019。",
      },
    ],
    stateNote:
      "撤票成功后票据进入已终止/已结束。提示承兑已签收的撤票会通知承兑人；存在生效保证时还会通知所有保证人；出票已登记且无保证时没有 CIM.019 通知。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.014.001 校验失败",
          "票据状态和保证关系不变",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据已进入流通、申请人不是出票人、流通标志不是待收票、金额或子票区间不一致、票据冻结/止付，或存在未完成的关联业务。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程只触达出票人（CIM.001.002 受理回执）；条件触达承兑人（仅已承兑撤票）和所有保证人（存在生效保证），均使用 CIM.019.001/AR02。撤票没有转发和签收环节。",
        next: "下一步：无，票据已终止",
      },
    },
    note: FLOW_NOTE,
  };
}
function nes015Flow() {
  const total = 7;
  return {
    id: "NES.015",
    code: "NES.015.001",
    shortCode: "NES.015",
    label: "不得转让撤销",
    status: "available",
    level: "进阶",
    summary:
      "当前持票人发起不得转让标记撤销，票交所校验流通状态、标记设立方和申请人后，向设置 EM01 的背书人（或出票人）转发申请并下发票据详情；背书人签收同意后，票交所把标记恢复为 EM00，持票人不变，后续转让不再带不得转让标志。",
    messageCount: total,
    partyCount: 3,
    stateChangeCount: 3,
    businessCase: "TRANSFERABILITY_REVOKE",
    parties: [
      initiatorParty(
        "票据系统 · 当前持票人渠道",
        "当前持票人 / 撤销申请人",
        "发起 NES.015.001",
      ),
      SIMULATOR_PARTY,
      receiverParty(
        "背书人 · 标记设立方",
        "设置 EM01 的直接前手背书人或出票人",
        "接收撤销申请与详情",
        "背书人",
      ),
    ],
    steps: [
      requestStep({
        id: "transferability-revoke-request",
        total,
        code: "NES.015.001",
        name: "不得转让撤销申请",
        title: "提交不得转让撤销申请",
        summary:
          "当前持票人提交票据包号、子票区间和金额，申请撤销票据上的 EM01 不得转让标记。",
        bullets: [
          "业务种类为 BC18 不得转让撤销。",
          "提示收票已签收、进入流通环节的票据才可发起。",
          "申请人必须是当前持票人；申请日期必须早于票面到期日。",
          "票据不能处于冻结或止付状态，已办理承兑人冻结登记的票据不能撤销。",
        ],
        fields: [
          ["报文编号", "NES.015.001"],
          ["方向", "上行 · 票据系统 → 票交所"],
          ["业务种类", "BC18 不得转让撤销"],
          ["票据状态", "已收票等流通状态"],
          ["流通标志", "可流通 / 不可转让"],
          ["不得转让标记", "EM01"],
          ["申请人", "当前持票人"],
        ],
      }),
      internalStep({
        id: "transferability-revoke-apply",
        title: "校验并确定标记设立方",
        summary:
          "票交所校验流通状态、申请人、到期日、金额区间和冻结止付，并确定为哪一位背书人（或出票人）设置过 EM01。",
        chips: ["受理校验", "标记来源", "背书人定位", "业务案例"],
        bullets: [
          "出票人或当前持票人的直接前手未标记不得转让的，票交所驳回。",
          "背书人标记了不得转让时，申请人信息必须与持票人一致。",
          "不得转让标记解除后不改变持票人，后续转让不再标记不得转让。",
        ],
        fields: [
          ["票据状态", "保持原状态"],
          ["流通标志", "保持原流通标志"],
          ["不得转让标记", "EM01"],
          ["标记设立方", "出票人或直接前手背书人"],
          ["业务案例", "TRANSFERABILITY_REVOKE"],
        ],
      }),
      receiptStep({
        id: "transferability-revoke-receipt",
        total,
        title: "返回受理确认",
        summary:
          "票交所确认不得转让撤销申请已受理，最终结果以第 7 步 CIM.004.002 为准。",
        bullets: [
          "处理码 R0I000000，说明为“不得转让标记撤销申请已受理”。",
          "受理确认回到实际票据系统渠道。",
          "受理不代表背书人已同意撤销。",
        ],
      }),
      forwardStep({
        id: "transferability-revoke-forward",
        total,
        title: "向背书人转发撤销申请",
        summary:
          "票交所把不得转让撤销申请转发给设置 EM01 的背书人（或出票人），供其签收或拒绝。",
        bullets: [
          "转发报文携带原 NES.015.001 正文。",
          "目标为标记设立方渠道，不是任意交易对手。",
          "外部渠道进入 Outbox；内部虚拟机构只保留报文和业务留痕。",
        ],
      }),
      detailStep({
        id: "transferability-revoke-detail",
        total,
        title: "下发票据详细信息",
        summary: "向背书人展示票据状态、金额、到期日、当前持票人和不得转让标记。",
        bullets: [
          "CIM.025.001 与 CIM.003.002 成对生成。",
          "票据状态和流通标志保持申请前值。",
          "当前持票人为撤销申请人，不因撤销改变。",
        ],
      }),
      receiverResponseStep({
        id: "transferability-revoke-response",
        total,
        title: "背书人签收或拒绝",
        summary:
          "背书人返回是否同意撤销不得转让标记；虚拟机构可自动应答，真实外部渠道必须等待真实回传。",
        bullets: [
          "SgnUpMk=SU00 同意撤销，SU01 拒绝。",
          "同意后票交所才把 EM01 恢复为 EM00。",
          "同机构分支不生成虚拟应答，等待人工签收。",
        ],
      }),
      receiverAckStep({
        id: "transferability-revoke-response-ack",
        total,
        title: "确认签收报文已接收",
        summary: "票交所向背书人确认应答已接收。",
        bullets: ["处理码 R0I000000。", "该确认不改变票据权属。"],
      }),
      finalResultStep({
        id: "transferability-revoke-result",
        total,
        title: "返回最终撤销结果",
        summary:
          "同意时不得转让标记恢复为 EM00，持票人不变；拒绝时保留 EM01。",
        bullets: [
          "SU00 → TRANSFERABILITY_REVOKED，mark=EM00。",
          "SU01 → TRANSFERABILITY_REVOKE_REJECTED，mark 保持 EM01。",
          "撤销后票据可继续转让，后续转让不再带不得转让标志。",
        ],
        fields: [
          ["报文编号", "CIM.004.002"],
          ["方向", "下行 · 票交所 → 票据系统"],
          ["最终结果", "SU00 成功 / SU01 拒绝"],
          ["票据状态", "保持原状态"],
          ["流通标志", "可流通"],
          ["不得转让标记", "EM00 / EM01"],
          ["状态事件", "TRANSFERABILITY_REVOKED / TRANSFERABILITY_REVOKE_REJECTED"],
          ["持票人", "不变"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "撤销申请前",
        status: "已收票等流通状态",
        circulation: "可流通 / 不可转让",
        event: "COLLECTION_ACCEPTED",
        note: "票据已进入流通且带 EM01 不得转让标记，由当前持票人申请撤销。",
      },
      {
        key: "pending",
        tone: "before",
        role: "等待背书人应答",
        status: "保持原状态",
        circulation: "可流通",
        event: "TRANSFERABILITY_REVOKE_PENDING",
        message: "NES.015.001",
        connector: "等待",
        note: "外部渠道不自动应答，撤票记录为 APPLIED，EM01 保持；只有真实 CIM.004.002 同意后才恢复 EM00。",
      },
      {
        key: "revoked",
        tone: "current",
        role: "背书人签收同意",
        status: "保持原状态",
        circulation: "可流通",
        event: "TRANSFERABILITY_REVOKED",
        message: "CIM.004.002",
        connector: "撤销",
        note: "EM01 恢复为 EM00，持票人不变，后续转让不再标记不得转让。",
      },
    ],
    stateNote:
      "不得转让撤销需要背书人（标记设立方）应答；成功后只解除 EM01 标记，不改变票据状态和持票人。拒绝时标记保持 EM01。",
    rules: {
      packageSegments: PACKAGE_SEGMENTS,
      subrange: SUBRANGE_RULE,
      failure: {
        title: "失败分支",
        chain: [
          "NES.015.001 校验失败",
          "票据标记和状态不变",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码",
        ],
        examples:
          "常见原因：票据尚未完成提示收票、没有 EM01 标记、标记不是当前持票人的直接前手或出票人所设、申请人不是当前持票人、申请日期不早于到期日、票据冻结/止付或已办理承兑人冻结登记。",
      },
      boundary: {
        title: "触达边界",
        text: "本流程触达标记设立方：CIM.003.002 转发撤销申请、CIM.025.001 下发详情、CIM.004.002 回传背书人应答；CIM.001.002 返回受理和应答确认，最终结果回到当前持票人。",
        next: "下一步：NES.006.001 背书转让或 NES.007.001 贴现",
      },
    },
    note: FLOW_NOTE,
  };
}
function plannedFlow(id, code, label, level, summary) {
  return {
    id,
    code,
    shortCode: id,
    label,
    status: "planned",
    level,
    summary,
  };
}

function mem006Flow() {
  return {
    id: "MEM.006",
    code: "MEM.006.001",
    shortCode: "MEM.006",
    label: "机构参与者信息维护申请",
    status: "available",
    level: "入门",
    summary:
      "机构参与者通过业务办理渠道向票交所提交机构参与者信息维护申请。票交所先返回 CIM.001.002 通用业务确认作为受理回执，再更新机构参与者主数据，生效后向所属渠道下发 MEM.005.002 创建修改机构参与者通知，并向发起渠道和其他所有直连渠道广播 MEM.002.002 机构参与者信息通知。本流程涉及三方、共 8 条报文，不产生票据报文，也不改变票据状态和资金。",
    messageCount: 8,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "机构参与者主数据变化",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "机",
        role: "机构参与者渠道",
        name: "票据系统 · 业务办理渠道",
        sub: "渠道 100000 / 机构参与者 100000001",
        tag: "发起 MEM.006.001",
        shortName: "发起渠道",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "受理、更新并广播",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "他",
        role: "其他机构参与者",
        name: "其他直连业务办理渠道",
        sub: "渠道 200000 / 100596 / 100597 / 100598",
        tag: "接收 MEM.002.002",
        shortName: "其他参与者",
      },
    ],
    steps: [
      requestStep({
        id: "branch-maintenance-request",
        total: 8,
        code: "MEM.006.001",
        name: "机构参与者信息维护申请",
        title: "提交机构参与者信息维护申请",
        summary:
          "业务办理渠道按 CPES 上行报文提交机构参与者定位信息和需要变更的主数据字段。",
        bullets: [
          "报文头发送参与者为业务办理渠道，接收参与者为票交所（000000），方向为 U。",
          "Brinfo 必填 MbrId（业务办理渠道代码）和 MainBrId（机构参与者代码），用于定位待维护记录。",
          "InfElmt 只填需要变更的字段：CorpRep 法人、RegCap 注册资本、Addr 地址、Attn 联系人、Tel 电话、FxCd 传真、ZpCd 邮编、Note 备注。",
          "未提交的字段保持原值；报文先通过 191 字节报文头、XML 安全解析、方向 XSD 和报文 ID 防重校验。",
        ],
        fields: [
          ["报文编号", "MEM.006.001"],
          ["方向", "上行 · 业务办理渠道 → 票交所"],
          ["定位字段", "MbrId + MainBrId"],
          ["可维护字段", "CorpRep / RegCap / Addr / Attn / Tel / FxCd / ZpCd / Note"],
          ["业务含义", "仅维护主数据，不涉及票据"],
          ["前置条件", "机构参与者已在票交所登记"],
        ],
      }),
      msgStep({
        id: "branch-maintenance-receipt",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "CIM.001.002",
        messageName: "通用业务确认",
        messageNumber: 2,
        total: 8,
        title: "返回通用业务确认（受理回执）",
        summary:
          "票交所先返回 CIM.001.002 通用业务确认，表示申请已受理；受理回执不代表主数据已经生效。",
        bullets: [
          "附录1 报文清单中 MEM.006.001 的“上行报文是否返回通用（交易）业务确认报文”为“是”。",
          "成功：PrcCd=R0I000000，报文时间与申请一致；失败：PrcCd=R0O100001，附失败原因。",
          "受理结果与业务结果分开：主数据是否生效、其他渠道是否同步，以 MEM.005.002/MEM.002.002 为准。",
          "确认报文回到发起渠道；机构 A 或外部渠道走统一下行回调地址。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 发起渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["报文关系", "CIM.001.002 ← MEM.006.001"],
          ["业务含义", "受理回执，不代表最终业务成功"],
        ],
      }),
      internalStep({
        id: "branch-maintenance-apply",
        title: "校验机构参与者、更新主数据并生成通知",
        summary:
          "模拟器在单个事务内定位机构参与者、合并变更字段、写入变更事件，并生成 MEM.005.002 和 MEM.002.002 通知。",
        chips: [
          "主体定位",
          "字段校验",
          "主数据更新",
          "变更事件",
          "生成通知",
        ],
        bullets: [
          "按 MbrId + MainBrId 查询 sim_branch_participant，未登记返回 BRANCH_NOT_FOUND。",
          "缺少 Brinfo 返回 BRANCH_INFO_MISSING；InfElmt 为空返回 BRANCH_CHANGES_MISSING。",
          "只覆盖报文提交的字段，其余字段保持原值；更新失败返回 BRANCH_MAINTENANCE_FAILED 并回滚。",
          "写入 BUSINESS_ENTITY_EVENT（实体 BRANCH、动作 UPDATED），保留变更前后快照。",
          "按更新后的主数据生成 1 条定向 MEM.005.002 和 5 条广播 MEM.002.002；原 MEM.006.001 标记 COMPLETED。",
        ],
        fields: [
          ["主数据表", "sim_branch_participant"],
          ["变更事件", "BRANCH · UPDATED"],
          ["通知报文", "MEM.005.002 + MEM.002.002"],
          ["票据状态", "不涉及"],
          ["资金清算", "不涉及"],
        ],
      }),
      msgStep({
        id: "branch-maintenance-created",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "MEM.005.002",
        messageName: "创建修改机构参与者通知",
        messageNumber: 3,
        total: 8,
        title: "向所属渠道下发创建修改机构参与者通知",
        summary:
          "票交所向机构参与者所属的业务办理渠道定向下发 MEM.005.002，携带变更后的完整主数据。",
        bullets: [
          "MEM.005.002 只发给 B/F/I 类业务办理渠道；本流程所属渠道为 100000。",
          "操作人类型 OprTp=OT02 业务办理渠道，层级 BrLv=1。",
          "报文包含机构参与者编码、类别、类型、状态、法人、地址、联系人、注册资本等完整字段。",
          "该通知与 MEM.002.002 内容基本一致，区别是定向发送且多出维护相关字段。",
        ],
        fields: [
          ["报文编号", "MEM.005.002"],
          ["方向", "下行 · 票交所 → 所属渠道"],
          ["操作人类型", "OT02 业务办理渠道"],
          ["机构参与者", "MbrId + BrId + BrCd"],
          ["处理规则", "渠道收到后更新本地机构参与者信息"],
        ],
      }),
      msgStep({
        id: "branch-maintenance-broadcast",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.002.002",
        messageName: "机构参与者信息通知",
        messageNumber: 4,
        total: 8,
        badge: "报文 04-08 / 08",
        title: "向所有直连渠道广播机构参与者信息通知",
        summary:
          "票交所按规范把被修改机构参与者的信息广播给所有直连业务办理渠道，各渠道同步更新本地主数据。",
        bullets: [
          "广播范围包括发起渠道 100000，以及其他直连渠道 200000、100596、100597、100598，共 5 条。",
          "内部虚拟渠道由模拟器内部投递；机构 A 或外部渠道进入统一下行 Outbox。",
          "通知内容为变更后的完整机构参与者信息，不涉及票据审批链。",
        ],
        fields: [
          ["报文编号", "MEM.002.002"],
          ["方向", "下行 · 票交所 → 所有直连渠道"],
          ["目标渠道", "100000 / 200000 / 100596 / 100597 / 100598"],
          ["报文数量", "5 条（含发起渠道）"],
          ["处理规则", "渠道收到后更新本地机构参与者信息"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "维护前",
        status: "机构参与者已登记",
        circulation: null,
        event: "—",
        message: "—",
        note: "只有已登记机构参与者可以维护；未登记返回 BRANCH_NOT_FOUND。",
      },
      {
        key: "accepted",
        tone: "current",
        role: "受理成功",
        status: "申请已受理",
        circulation: null,
        event: "—",
        message: "CIM.001.002",
        connector: "受理",
        note: "通用业务确认只表示申请已受理，主数据尚未生效。",
      },
      {
        key: "updated",
        tone: "current",
        role: "维护成功并通知",
        status: "机构参与者信息已更新",
        circulation: null,
        event: "BRANCH · UPDATED",
        message: "MEM.005.002 / MEM.002.002",
        connector: "更新成功",
        note: "只覆盖报文提交的字段，其余主数据保持原值；变更后向所属渠道和所有直连渠道下发通知。",
      },
      {
        key: "synced",
        tone: "planned",
        role: "其他渠道同步",
        status: "各渠道更新本地主数据",
        circulation: null,
        event: "—",
        message: "MEM.002.002",
        connector: "通知",
        note: "发起渠道和其他直连渠道收到通知后更新本地机构参与者信息。",
      },
    ],
    stateNote:
      "本流程先返回 CIM.001.002 受理回执，再更新主数据并下发 MEM.005.002/MEM.002.002；不改变票据状态、不产生票据报文和资金流。",
    rules: {
      description:
        "机构参与者定位、可维护字段、失败分支和通知触达范围。",
      failure: {
        title: "失败分支",
        small: "不更新主数据、不发送通知",
        chain: [
          "MEM.006.001 校验失败",
          "不更新机构参与者主数据",
          "原报文标记 REJECTED",
          "CIM.001.002 返回失败码，不发送 MEM.005/MEM.002",
        ],
        examples:
          "常见原因：MbrId 或 MainBrId 缺失、机构参与者未登记、InfElmt 为空、注册资本格式错误、并发更新冲突。",
      },
      boundary: {
        title: "触达边界",
        text: "受理阶段只回 CIM.001.002；主数据生效后向所属渠道发 1 条 MEM.005.002，并向所有直连渠道广播 5 条 MEM.002.002。不涉及 CIM.003.002、CIM.025.001、CIM.004.002 票据审批链，也不产生资金清算报文。",
        next: "下一步：更新后的机构参与者信息参与 NES/CIM 业务的主体准入校验",
      },
    },
    extraRules: [
      {
        title: "可维护字段",
        badge: "InfElmt",
        text: "法人 CorpRep、注册资本 RegCap、地址 Addr、联系人 Attn、电话 Tel、传真 FxCd、邮编 ZpCd、备注 Note；未提交字段保持不变。",
      },
      {
        title: "通知范围",
        badge: "MEM.002.002",
        text: "发起渠道 1 条 MEM.005.002 + 所有直连渠道 5 条 MEM.002.002（100000、200000、100596、100597、100598），共 7 条下行通知。",
      },
      {
        title: "受理与结果分离",
        badge: "CIM.001.002",
        text: "CIM.001.002 是通用业务确认，只表示申请已受理；主数据是否生效、其他渠道是否同步，以 MEM.005.002/MEM.002.002 通知为准。",
      },
    ],
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.006.001/MEM.005.002/MEM.002.002 和附录1报文清单整理；模拟器已按该链路生成 CIM.001.002 受理回执、MEM.005.002 定向通知和 MEM.002.002 广播。",
  };
}function mem007Flow() {
  return {
    id: "MEM.007",
    code: "MEM.007.001",
    shortCode: "MEM.007",
    label: "企业参与者信息维护申请",
    status: "available",
    level: "进阶",
    summary:
      "企业参与者（客户）通过业务办理渠道向票交所报备企业新增、修改或注销。报文按 ChgCtgy 区分 CC00 新增、CC01 维护、CC02 注销，并携带统一社会信用代码、企业名称和银行结算账户操作；票交所校验企业状态、账户操作和未结清业务后更新企业主数据、票据账户和结算账户，回 CIM.001.002 受理结果。本流程只涉及业务办理渠道和票交所两方。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "企业参与者主数据变化",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "企",
        role: "企业客户渠道",
        name: "票据系统 · 企业业务办理渠道",
        sub: "渠道 100000 / 企业 91310000MA1K3A001X",
        tag: "发起 MEM.007.001",
        shortName: "企业客户渠道",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "校验并更新企业主数据",
        shortName: "票交所仿真",
      },
    ],
    steps: [
      requestStep({
        id: "enterprise-maintenance-request",
        total: 2,
        code: "MEM.007.001",
        name: "企业参与者信息维护申请",
        title: "提交企业参与者信息维护申请",
        summary:
          "企业客户渠道提交企业识别信息、维护类型以及需要新增、修改或删除的银行结算账户。",
        bullets: [
          "RgstInf/AppBrId 声明登记申请人业务办理渠道；BusiInf/ChgCtgy 声明维护类型。",
          "CC00 新增：企业未在当前渠道报备，且必须至少报备一个银行结算账户（AcctOperTp=OT01）。",
          "CC01 维护：按 SubChgCtgy（SC01-SC06）和 SCOperTp 只处理一类变更，同一报文只能包含一个账户操作。",
          "CC02 注销：要求已删除全部银行结算账户，且不存在未结清票据或未完成业务。",
        ],
        fields: [
          ["报文编号", "MEM.007.001"],
          ["方向", "上行 · 企业客户渠道 → 票交所"],
          ["维护类型", "CC00 新增 / CC01 维护 / CC02 注销"],
          ["企业识别", "SocCode 统一社会信用代码 + Name 企业名称"],
          ["结算账户", "CorpAcctInf / AcctOperTp / Acct / AcctSvcr"],
          ["业务含义", "仅维护企业主数据，不涉及票据"],
        ],
      }),
      internalStep({
        id: "enterprise-maintenance-apply",
        title: "校验企业状态、账户操作和未结清业务",
        summary:
          "模拟器按维护类型分别处理新增、修改和注销，在同一事务内更新企业主档、票据账户、结算账户和变更事件。",
        chips: [
          "企业定位",
          "维护类型",
          "账户校验",
          "未结清校验",
          "主数据更新",
          "变更事件",
        ],
        bullets: [
          "CC00：同渠道已报备返回 CUSTOMER_ALREADY_EXISTS；缺少结算账户返回 SETTLEMENT_ACCOUNT_REQUIRED，每个报文只允许一个账户操作。",
          "CC01：企业未报备返回 ENTERPRISE_NOT_REPORTED；账户操作缺失或类型无效分别返回 SETTLEMENT_ACCOUNT_MISSING / CUSTOMER_ACCOUNT_OPERATION_INVALID。",
          "CC02：仍存在有效结算账户返回 SETTLEMENT_ACCOUNTS_NOT_DELETED，存在未结清票据返回 UNSETTLED_BUSINESS_EXISTS。",
          "更新 sim_enterprise_customer、sim_enterprise_ticket_account、sim_enterprise_settlement_account，并写入 BUSINESS_ENTITY_EVENT（ENTERPRISE / CREATED、UPDATED、CANCELED）。",
          "生成 CIM.001.002 受理确认；任何校验失败都回滚并返回失败码。",
        ],
        fields: [
          ["企业主档", "sim_enterprise_customer"],
          ["票据账户", "sim_enterprise_ticket_account"],
          ["结算账户", "sim_enterprise_settlement_account"],
          ["变更事件", "ENTERPRISE · CREATED / UPDATED / CANCELED"],
          ["票据状态", "不涉及"],
          ["资金清算", "不涉及"],
        ],
      }),
      receiptStep({
        id: "enterprise-maintenance-result",
        total: 2,
        title: "返回企业参与者维护结果",
        summary:
          "票交所通过通用业务确认报文返回新增、修改或注销结果，失败时附处理码和原因。",
        bullets: [
          "成功：PrcCd=R0I000000，Note 返回“企业参与者信息维护成功”。",
          "失败：PrcCd=R0O100001，原报文标记 REJECTED，并写入失败事件。",
          "确认报文直接回到发起渠道；机构 A 或外部渠道按统一下行回调地址投递。",
          "报文可父子关联，在报文查询中查看申请与确认的完整对话链。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 企业客户渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["报文关系", "CIM.001.002 ← MEM.007.001"],
          ["业务结果", "SUCCESS / FAILURE"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "维护前",
        status: "未报备 / 已报备",
        circulation: null,
        event: "—",
        message: "—",
        note: "CC00 要求企业未报备；CC01、CC02 要求企业已报备。",
      },
      {
        key: "active",
        tone: "current",
        role: "报备生效",
        status: "已报备（ACTIVE）",
        circulation: null,
        event: "ENTERPRISE · CREATED / UPDATED",
        message: "MEM.007.001",
        connector: "CC00 新增 / CC01 维护",
        note: "企业主档、票据账户和结算账户在同一事务内建立或更新。",
      },
      {
        key: "canceled",
        tone: "planned",
        role: "企业注销",
        status: "已注销（CANCELED）",
        circulation: null,
        event: "ENTERPRISE · CANCELED",
        message: "MEM.007.001",
        connector: "CC02 注销",
        note: "注销前必须删除全部结算账户且无未结清票据；票据账户同步置为 CANCELED。",
      },
    ],
    stateNote:
      "企业参与者主数据决定企业能否办理票据业务；本流程只变更企业主数据、票据账户和结算账户，不改变票据状态，也不产生票据报文和资金流。",
    rules: {
      description:
        "维护类型、账户与未结清校验、失败分支和报文触达边界。",
      failure: {
        title: "失败分支",
        small: "不更新企业主数据",
        chain: [
          "MEM.007.001 校验失败",
          "不更新企业、账户和票据账户",
          "原报文标记 REJECTED",
          "CIM.001.002 返回 R0O100001",
        ],
        examples:
          "常见原因：SocCode 或 Name 缺失、CC00 重复报备、CC01/CC02 企业未报备、同一报文包含多个账户操作、CC02 仍存在结算账户或未结清票据。",
      },
      boundary: {
        title: "触达边界",
        text: "只在企业客户渠道和票交所之间完成申请与确认，不向其他机构转发，也不下发票据详情或清算结果。",
        next: "下一步：企业主数据参与 NES 出票、背书、贴现等业务的主体准入校验",
      },
    },
    extraRules: [
      {
        title: "维护类型",
        badge: "ChgCtgy",
        text: "CC00 新增（至少一个 OT01 结算账户）、CC01 维护（SC01-SC06 子类 + SCOperTp）、CC02 注销（先删账户、无未结清业务）。",
      },
      {
        title: "账户操作约束",
        badge: "CorpAcctInf",
        text: "OT01 新增 / OT02 修改 / OT03 删除；同一报文只允许一个账户操作，避免部分成功。",
      },
      {
        title: "未结清业务校验",
        badge: "CC02",
        text: "注销前必须删除全部银行结算账户，且该企业不存在未结清票据或未完成业务；否则返回 UNSETTLED_BUSINESS_EXISTS。",
      },
    ],
    note: FLOW_NOTE,
  };
}

function mem001Flow() {
  return {
    id: "MEM.001",
    code: "MEM.001.002",
    shortCode: "MEM.001",
    label: "业务办理渠道信息通知",
    status: "available",
    level: "入门",
    summary:
      "票交所完成业务办理渠道报备或信息变更后，向目标渠道下发 MEM.001.002。接收渠道按报文更新渠道主数据；本通知没有专用业务应答，不产生票据报文、票据状态变化或资金流。模拟器在内部虚拟渠道和真实下行两种模式下都会同步更新本机渠道主数据并追加变更事件。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "业务办理渠道主数据变化",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "维护渠道并生成 MEM.001.002",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "渠",
        role: "业务办理渠道",
        name: "票据系统 · 业务办理渠道",
        sub: "渠道 100596 / 100597 / 100598 / 100000 / 200000",
        tag: "接收并更新渠道主数据",
        shortName: "接收渠道",
      },
    ],
    steps: [
      internalStep({
        id: "channel-notification-prepare",
        title: "票交所维护渠道主数据并生成通知",
        summary:
          "场务维护业务办理渠道后，票交所按变更结果生成 MEM.001.002，并按目标渠道决定本机模拟或真实下行。",
        chips: ["渠道维护", "字段校验", "主数据更新", "生成通知"],
        bullets: [
          "MbrId 为业务办理渠道代码；MbrTp、MbrNm、MbrSts 为必填，AltrnTp 区分 AT01 新增和 AT02 修改。",
          "SocCode、MbrAcctSvcr、ClearMode、SettleConfirm 按需下发；ClearMode 为 CLE001/CLE002/CLE003，SettleConfirm 为 1 有/2 无。",
          "目标为内部虚拟渠道时走统一入站流程；目标为机构 A 或外部渠道时登记真实下行 Outbox；两种模式都同步更新本机 sim_business_channel。",
          "每次应用都写入 BUSINESS_ENTITY_EVENT（CHANNEL · CREATED/UPDATED），保留变更前后快照。",
        ],
        fields: [
          ["报文编号", "MEM.001.002"],
          ["方向", "下行 · 票交所 → 业务办理渠道"],
          ["渠道定位", "MbrId，6 位数字"],
          ["必填字段", "MbrTp / MbrNm / MbrSts"],
          ["可选字段", "SocCode / MbrAcctSvcr / ClearMode / SettleConfirm"],
          ["本地落库", "sim_business_channel"],
          ["变更事件", "CHANNEL · CREATED / UPDATED"],
        ],
      }),
      msgStep({
        id: "channel-notification-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.001.002",
        messageName: "业务办理渠道信息通知",
        messageNumber: 1,
        total: 1,
        title: "下发业务办理渠道信息通知",
        summary:
          "接收渠道按 XSD 解析 MbrInfElmt，并按 MbrId 新增或更新渠道主数据。",
        bullets: [
          "MbrInfElmt 至少一条；同一报文可携带多条渠道记录，按 MbrId 逐条定位。",
          "通知只更新渠道主数据，不创建业务应答，也不改变票据状态和资金。",
          "内部渠道由模拟器直接完成；外部渠道通过统一回调地址发送，HTTP 2xx 才视为发送成功。",
          "重复 MsgId 被幂等拦截，不重复产生主数据变更。",
        ],
        fields: [
          ["报文编号", "MEM.001.002"],
          ["方向", "下行 · 票交所 → 业务办理渠道"],
          ["业务对象", "MbrInfElmt / MbrId"],
          ["变更类型", "AT01 新增 / AT02 修改"],
          ["签名", "CdesSgntr，本期为占位签名"],
          ["业务应答", "无专用应答"],
          ["目标渠道", "内部虚拟渠道或外部回调渠道"],
        ],
      }),
    ],
    stateDescription:
      "本流程不改变票据状态，只记录业务办理渠道主数据的新增或修改。",
    states: [
      {
        key: "before",
        tone: "before",
        role: "变更前",
        status: "渠道已登记 / 未登记",
        circulation: null,
        event: "—",
        message: "—",
        note: "目标渠道可能已存在，也可能是首次报备的新渠道。",
      },
      {
        key: "active",
        tone: "current",
        role: "通知生效",
        status: "渠道主数据已更新",
        circulation: null,
        event: "CHANNEL · CREATED / UPDATED",
        message: "MEM.001.002",
        connector: "AT01 新增 / AT02 修改",
        note: "渠道名称、类别、状态、统一社会信用代码和清算信息按报文更新。",
      },
    ],
    stateNote:
      "渠道主数据决定该渠道能否继续参与业务主体报备和票据业务；本流程只维护渠道主数据。",
    rules: {
      description: "变更类型、字段约束、内外部路由和失败分支。",
      failure: {
        title: "失败分支",
        small: "不更新渠道主数据",
        chain: [
          "MEM.001.002 字段或 XSD 校验失败",
          "不写入 sim_business_channel",
          "不生成变更事件",
          "协议失败留痕",
        ],
        examples:
          "常见原因：MbrId 不是 6 位数字、MbrTp/MbrSts 枚举非法、SocCode 不是 18 位、MbrAcctSvcr 不是 12 位、ClearMode/SettleConfirm 非法。",
      },
      boundary: {
        title: "触达边界",
        text: "通知由票交所下发给目标业务办理渠道，不需要接收方回执；内部虚拟渠道只在本机完成，外部渠道只登记真实下行任务。",
        next: "下一步：渠道主数据参与后续机构参与者、交易员和企业报备校验",
      },
      extraRules: [
        {
          title: "变更类型",
          badge: "AltrnTp",
          text: "AT01 新增渠道，AT02 修改渠道；页面默认 AT02，可按实际变更选择。",
        },
        {
          title: "清算字段",
          badge: "ClearMode",
          text: "CLE001 模式一（人行清算账户）、CLE002 模式二（票交所资金账户-法人渠道）、CLE003 模式三（票交所资金账户-资管类渠道）。",
        },
        {
          title: "结算确认",
          badge: "SettleConfirm",
          text: "1 有、2 无；仅清算模式二下发，其他模式可留空。",
        },
      ],
    },
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.001.002 和附录1报文清单整理；模拟器在本机模拟和真实下行两种模式下都会同步更新渠道主数据。",
  };
}

function mem002Flow() {
  return {
    id: "MEM.002",
    code: "MEM.002.002",
    shortCode: "MEM.002",
    label: "机构参与者信息通知",
    status: "available",
    level: "入门",
    summary:
      "票交所场务新增、修改或注销机构参与者后，向全市场所有直连业务办理渠道广播 MEM.002.002（传输头接收方固定 999999）。通知携带机构参与者代码、21 位编码、机构类别与法人级别、机构/交易/托管状态、大额行号和联系信息；同事务更新本机机构参与者主数据，并按去重后的外部回调地址扇出下行任务，不要求业务应答，也不改变票据状态和资金。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "机构参与者主数据变化",
    stateDescription:
      "本流程只广播并更新机构参与者公开主数据（sim_branch_participant），不改变票据状态，也不产生资金清算。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "维护机构并广播 MEM.002.002",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "全",
        role: "全市场直连渠道",
        name: "全市场所有直连业务办理渠道",
        sub: "传输头接收方固定 999999 · 覆盖全部在用直连渠道",
        tag: "接收并同步机构主数据",
        shortName: "全市场渠道",
      },
    ],
    steps: [
      internalStep({
        id: "branch-broadcast-prepare",
        title: "票交所校验机构字段、更新主数据并生成广播报文",
        summary:
          "场务新增或变更机构参与者后，模拟器在同一事务内完成字段校验、主数据落库、变更事件留痕和 down/MEM.002.002.xsd 组装校验。",
        chips: ["机构校验", "21位编码", "主数据更新", "变更事件", "全市场广播"],
        bullets: [
          "以 6 位所属渠道 MbrId + 9 位机构号 BrId 定位机构参与者；未填 21 位机构编码 BrCd 时按法人级别、类型、渠道、省市和机构号自动生成。",
          "必填 AltrnTp（AT01 新增 / AT02 修改）、BrTp（1—8）、BrClss（3 位机构类别）、FullNmZh、ShrtNmZh、BrCorpClss（CC00—CC02）以及 BrSts/TxAcctSts/RegAcctSts（ST01 正常 / ST02 冻结 / ST03 注销）。",
          "同步写入或更新 sim_branch_participant，并记录 BUSINESS_ENTITY_EVENT（BRANCH · CREATED / UPDATED），未传入的扩展字段保留原值。",
          "传输头接收方固定 999999（EX_TO_ALL）；按所有在用外部直连渠道的最终回调地址去重扇出 Outbox，全部为内部渠道时不写 Outbox。",
        ],
        fields: [
          ["报文编号", "MEM.002.002"],
          ["方向", "下行 · 票交所 → 全市场直连渠道（999999）"],
          ["机构定位", "MbrId（6 位）+ BrId（9 位）+ BrCd（21 位）"],
          ["变更类型", "AT01 新增 / AT02 修改"],
          ["状态字段", "BrSts / TxAcctSts / RegAcctSts（ST01—ST03）"],
          ["行号与扩展", "SysPartyAcctSvcr / EcdsAcctSvcr / EcdsAcctId / LEIcode"],
          ["本地落库", "sim_branch_participant"],
          ["变更事件", "BRANCH · CREATED / UPDATED"],
        ],
      }),
      msgStep({
        id: "branch-broadcast-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.002.002",
        messageName: "机构参与者信息通知",
        messageNumber: 1,
        total: 1,
        title: "向全市场直连渠道广播机构参与者信息通知",
        summary:
          "票交所下发接收方为 999999 的 MEM.002.002 广播报文，各直连渠道按 BrInfElmt 同步更新本地机构参与者台账。",
        bullets: [
          "除在“业务主体”页单独发起广播外，MEM.006.001 维护生效、MEM.005.002 勾选联动广播、MEM.004.002 承接生效勾选注销广播均会联动触发 MEM.002.002。",
          "与 MEM.005.002 的区别：MEM.002.002 面向全市场广播且只携带公开机构信息，不包含内部账户、交易/托管账号、资金账号及机构管理员信息。",
          "内部虚拟渠道仅本机留痕并标记 COMPLETED；外部直连渠道按回调地址去重登记 Outbox，HTTP 2xx 视为投递成功。",
          "通知类报文无专用业务应答，重复 MsgId 幂等拦截，不改变票据状态和资金。",
        ],
        fields: [
          ["报文编号", "MEM.002.002"],
          ["方向", "下行 · 票交所 → 全市场直连渠道"],
          ["传输头接收方", "999999（全市场广播）"],
          ["业务对象", "BrInfElmt / MbrId / BrId"],
          ["变更类型", "AT01 新增 / AT02 修改"],
          ["签名", "CdesSgntr"],
          ["业务应答", "无专用应答"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "通知前",
        status: "机构已登记 / 未登记",
        circulation: null,
        event: "—",
        message: "—",
        note: "可对新设机构做 AT01 新增广播，或对已报备机构做 AT02 变更/注销广播。",
      },
      {
        key: "active",
        tone: "current",
        role: "广播生效",
        status: "机构主数据已更新（ST01 / ST02）",
        circulation: null,
        event: "BRANCH · CREATED / UPDATED",
        message: "MEM.002.002",
        connector: "AT01 / AT02",
        note: "本机机构主数据与变更事件落库，外部直连渠道按回调地址去重扇出。",
      },
      {
        key: "canceled",
        tone: "planned",
        role: "机构注销",
        status: "机构已注销（ST03）",
        circulation: null,
        event: "BRANCH · UPDATED",
        message: "MEM.002.002",
        connector: "注销 ST03",
        note: "机构注销广播常伴随 TxAcctSts/RegAcctSts 同步置为 ST03（如 MEM.004 承接生效联动注销）。",
      },
    ],
    stateNote:
      "MEM.002.002 是机构参与者的全市场公开同步通知，不产生票据报文或资金清算；其主数据直接参与后续 NES/CIM 业务的机构准入与行号校验。",
    rules: {
      description: "机构主数据字段、全市场广播去重扇出、联动来源和失败分支。",
      failure: {
        title: "失败分支",
        small: "不更新机构主数据、不发广播",
        chain: [
          "机构字段或 down/MEM.002.002.xsd 校验失败",
          "不写入 sim_branch_participant",
          "不生成变更事件与 Outbox",
          "接口返回校验错误码",
        ],
        examples:
          "常见原因：MbrId 不是 6 位或渠道未报备、BrId 不是 9 位数字、BrCd 不是 21 位数字、BrSts 不在 ST01—ST03、SocCode/行号格式非法、存在外部直连渠道但未配置下行回调地址。",
      },
      boundary: {
        title: "触达边界",
        text: "固定向全市场在用直连渠道广播（接收方 999999），多个外部渠道共享同一回调地址时自动去重为单条 Outbox；不需要接收方回执，也不修改票据主档。",
        next: "下一步：更新后的机构参与者主数据参与业务办理与交易员归属校验",
      },
      extraRules: [
        {
          title: "与 MEM.005 分工",
          badge: "MEM.002 / 005",
          text: "MEM.002.002 面向全市场广播公开机构主数据；MEM.005.002 定向发给所属渠道并额外携带 OprTp、BrLv、账户/资金账号与管理员信息。",
        },
        {
          title: "广播去重扇出",
          badge: "999999",
          text: "生成单条接收方为 999999 的报文留痕，并按外部在用直连渠道解析后的回调 URL 去重创建 Outbox 任务。",
        },
        {
          title: "多路径联动触发",
          badge: "联动广播",
          text: "除单独广播外，MEM.006 维护成功自动广播；MEM.005 支持勾选联动广播；MEM.004 承接生效时支持勾选联动广播原机构 ST03 注销快照。",
        },
      ],
    },
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.002.002 和模拟器 BusinessSubjectNotificationService / BusinessSubjectMessageService 实现整理。",
  };
}

function mem003Flow() {
  return {
    id: "MEM.003",
    code: "MEM.003.002",
    shortCode: "MEM.003",
    label: "机构参与者交易员信息通知",
    status: "available",
    level: "入门",
    summary:
      "票交所场务新增或变更机构参与者交易员后，向不含供应链/B2B 平台的直连业务办理渠道广播 MEM.003.002（传输头接收方固定 999999）。报文携带所属渠道、所属机构、交易员用户 ID、用户类别、身份、姓名、状态和联系信息；同事务写入本机交易员主数据并按外部回调地址去重扇出，无专用业务应答，不改变票据状态或资金。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "交易员主数据变化",
    stateDescription:
      "本流程只维护机构参与者项下的交易员主数据（sim_branch_trader），不改变票据状态，也不产生资金清算。",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "维护交易员并广播 MEM.003.002",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "员",
        role: "非平台直连渠道",
        name: "非平台直连业务办理渠道",
        sub: "传输头接收方固定 999999 · 自动排除 MT05/MT06 平台渠道",
        tag: "接收并同步交易员主数据",
        shortName: "非平台渠道",
      },
    ],
    steps: [
      internalStep({
        id: "trader-broadcast-prepare",
        title: "票交所校验所属机构与交易员字段并落库",
        summary:
          "场务维护交易员前先校验所属机构参与者已报备，再在同一事务内写入 sim_branch_trader、追加变更事件并按 down/MEM.003.002.xsd 生成广播报文。",
        chips: ["所属机构校验", "字段校验", "交易员落库", "变更事件", "非平台广播"],
        bullets: [
          "先按 MbrId（6 位渠道）+ BrId（9 位机构号）查询 sim_branch_participant，所属机构未报备时返回 BRANCH_NOT_FOUND。",
          "交易员以 MbrId + BrId + UsrId（1—10 位字母数字）为稳定唯一键；必填 UsrTp（UT01—UT04）、UsrRole（UR01 交易员 / UR02 非交易员）、UsrNm 和 UsrSts（US01—US04）。",
          "支持可选地址 Addr、电话 Tel、手机公开标志 CelPubMk（1 公开 / 0 不公开）、手机 Cel、邮箱 Email、个性签名和备注 Note1/Note2。",
          "写入或更新 sim_branch_trader，记录 BUSINESS_ENTITY_EVENT（TRADER · CREATED / UPDATED），并生成接收方为 999999 的 MEM.003.002 广播报文。",
        ],
        fields: [
          ["报文编号", "MEM.003.002"],
          ["方向", "下行 · 票交所 → 非平台直连渠道（999999）"],
          ["交易员定位", "MbrId + BrId + UsrId（1—10 位）"],
          ["变更类型", "AT01 新增 / AT02 修改"],
          ["类别与身份", "UsrTp（UT01—UT04）/ UsrRole（UR01—UR02）"],
          ["状态枚举", "UsrSts（US01—US04）"],
          ["本地落库", "sim_branch_trader"],
          ["变更事件", "TRADER · CREATED / UPDATED"],
        ],
      }),
      msgStep({
        id: "trader-broadcast-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.003.002",
        messageName: "机构参与者交易员信息通知",
        messageNumber: 1,
        total: 1,
        title: "向非平台直连渠道广播交易员信息通知",
        summary:
          "票交所向不含供应链/B2B 平台的在用直连渠道广播 MEM.003.002，接收渠道按 TrdrInfElmt 逐条同步本地交易员主数据。",
        bullets: [
          "按《业务主体分册》规范，交易员广播仅发送给银行、非银等非平台直连渠道，扇出时自动排除 MT05（供应链平台）和 MT06（B2B 平台）渠道。",
          "同一报文 TrdrInfElmt 支持携带单条或多条交易员记录，按 MbrId + BrId + UsrId 逐条新增或更新。",
          "内部虚拟渠道仅本机留痕；外部非平台渠道按最终回调地址去重登记 Outbox，HTTP 2xx 视为发送成功。",
          "无专用业务应答，不涉及票据审批链；若所属机构后续经 MEM.004.002 承接生效，名下在用交易员会自动停用并留痕。",
        ],
        fields: [
          ["报文编号", "MEM.003.002"],
          ["方向", "下行 · 票交所 → 非平台直连渠道"],
          ["传输头接收方", "999999（非平台直连广播）"],
          ["排除范围", "MT05 供应链平台 / MT06 B2B 平台"],
          ["业务对象", "TrdrInfElmt / MbrId / BrId / UsrId"],
          ["签名", "CdesSgntr"],
          ["业务应答", "无专用应答"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "通知前",
        status: "交易员未登记 / 已登记",
        circulation: null,
        event: "—",
        message: "—",
        note: "要求所属机构参与者（MbrId + BrId）已先完成报备。",
      },
      {
        key: "active",
        tone: "current",
        role: "通知生效",
        status: "交易员主数据已更新",
        circulation: null,
        event: "TRADER · CREATED / UPDATED",
        message: "MEM.003.002",
        connector: "AT01 / AT02",
        note: "本机交易员台账同步更新，并向非平台直连渠道广播。",
      },
    ],
    stateNote:
      "MEM.003.002 仅维护交易员主数据并广播给非平台直连渠道，不改变票据状态或资金；交易员可用性同时受所属机构承接注销联动影响。",
    rules: {
      description: "所属机构前置依赖、排除平台渠道广播、字段约束和失败分支。",
      failure: {
        title: "失败分支",
        small: "不更新交易员主数据、不发广播",
        chain: [
          "所属机构未报备或字段校验失败",
          "不写入 sim_branch_trader",
          "不生成变更事件与 Outbox",
          "接口返回校验错误码",
        ],
        examples:
          "常见原因：BRANCH_NOT_FOUND（所属机构未报备）、UsrId 不是 1—10 位字母数字、UsrTp/UsrRole/UsrSts 枚举非法、CelPubMk 不是 0/1、存在外部非平台渠道但未配置回调地址。",
      },
      boundary: {
        title: "触达边界",
        text: "传输头接收方固定 999999，但扇出目标自动排除 MT05/MT06 平台渠道，仅触达在用非平台直连渠道；内部渠道仅本机落库，不需要接收方业务应答。",
        next: "下一步：在“业务主体 → 渠道与承接关系”或“变更历史”核对交易员记录",
      },
      extraRules: [
        {
          title: "排除平台渠道",
          badge: "非平台广播",
          text: "与 MEM.001/002/004 全市场广播不同，MEM.003.002 自动跳过 MT05（供应链）和 MT06（B2B）平台渠道。",
        },
        {
          title: "机构前置依赖",
          badge: "BRANCH_NOT_FOUND",
          text: "交易员归属具体机构参与者；若 MbrId + BrId 尚未登记，通知落库前即被拒绝。",
        },
        {
          title: "承接联动停用",
          badge: "MEM.004 联动",
          text: "所属机构通过 MEM.004.002 被承接生效时，原机构名下在用交易员同步置为停用并写 TRADER 变更事件；撤销承接时可恢复。",
        },
      ],
    },
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.003.002 和模拟器非平台广播规则整理。",
  };
}

function mem005Flow() {
  return {
    id: "MEM.005",
    code: "MEM.005.002",
    shortCode: "MEM.005",
    label: "创建修改机构参与者通知",
    status: "available",
    level: "进阶",
    relatedCodes: ["MEM.002.002"],
    summary:
      "票交所场务新增或修改机构参与者（或受理 MEM.006.001 维护申请）后，向该机构所属业务办理渠道定向下发 MEM.005.002。除公共机构信息外，还携带操作人类型 OprTp、机构层级 BrLv、机构内部账户、交易/托管账号、票交所资金账号及机构管理员信息；在业务主体页主动发起时，支持勾选同事务一键联动全市场广播 MEM.002.002。",
    messageCount: 2,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "机构参与者定向同步与联动广播",
    stateDescription:
      "本流程先向所属业务办理渠道定向下发完整机构与账号信息（MEM.005.002），并可同事务联动全市场广播公开快照（MEM.002.002）；不涉及票据状态和资金清算。",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "属",
        role: "机构所属渠道",
        name: "机构参与者所属业务办理渠道",
        sub: "按 MbrId 定向接收完整账号与管理员配置",
        tag: "定向接收 MEM.005.002",
        shortName: "所属渠道",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "定向下发并可选联动广播",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "全",
        role: "全市场直连渠道",
        name: "全市场所有直连业务办理渠道",
        sub: "勾选联动广播时按 999999 接收公开快照",
        tag: "可选接收 MEM.002.002",
        shortName: "全市场渠道",
      },
    ],
    steps: [
      internalStep({
        id: "branch-unicast-prepare",
        title: "票交所校验机构与所属渠道专有字段并落库",
        summary:
          "模拟器校验机构主数据及 MEM.005 专属的操作人类型、层级、账户与管理员字段，同事务更新 sim_branch_participant 并写入变更事件。",
        chips: ["机构校验", "OprTp/BrLv", "账号与管理员", "主数据落库", "定向路由"],
        bullets: [
          "传输头接收方自动取机构所属渠道 MbrId（定向单播），若为外部渠道且未配置该渠道或全局下行回调地址，则直接报错 DOWNLINK_ENDPOINT_NOT_CONFIGURED。",
          "相对 MEM.002.002 额外包含：操作人类型 OprTp（OT01 场务 / OT02 业务办理渠道）、机构层级 BrLv（默认 1）、机构内部账户（BrAcctSvcr/BrAcctNm/BrAcctId）、交易账号 TxAcctId、托管账号 RegAcctId、资金账号 FAcctNo、非银出金账户及管理员 1/2（BrAdmId/Nm/Sts）。",
          "按 down/MEM.005.002.xsd 校验并应用到本机 sim_branch_participant；可选行号 BrAcctSvcr 缺省时保留原系统行号，不误清空已有主数据。",
          "写入 BUSINESS_ENTITY_EVENT（BRANCH · CREATED / UPDATED），记录变更前后完整快照。",
        ],
        fields: [
          ["报文编号", "MEM.005.002"],
          ["方向", "下行 · 票交所 → 机构所属渠道（定向）"],
          ["专属控制字段", "OprTp（OT01 场务 / OT02 渠道）+ BrLv"],
          ["专属账户字段", "BrAcct* / TxAcctId / RegAcctId / FAcctNo / NonBk*"],
          ["管理员字段", "BrAdmId1/Nm1/Sts1、BrAdmId2/Nm2/Sts2"],
          ["本地落库", "sim_branch_participant"],
          ["变更事件", "BRANCH · CREATED / UPDATED"],
        ],
      }),
      msgStep({
        id: "branch-unicast-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "MEM.005.002",
        messageName: "创建修改机构参与者通知",
        messageNumber: 1,
        total: 2,
        title: "向机构所属渠道定向下发创建修改机构参与者通知",
        summary:
          "票交所把包含内部账户、交易/托管账号、资金账号和管理员信息的完整机构快照定向发给所属业务办理渠道。",
        bullets: [
          "由场务主动发起时 OprTp 默认 OT01；由 MEM.006.001 维护申请触发时 OprTp 固定为 OT02（业务办理渠道）。",
          "若所属渠道为内部虚拟渠道，仅本机落库留痕并标记 COMPLETED/NOT_REQUIRED；若为外部渠道，登记 1 条定向 Outbox 任务。",
          "本通知定向触达机构所属渠道，不暴露该机构的资金账号、内部账户和管理员信息给其他市场成员。",
          "无专用业务应答，不涉及票据状态和资金清算。",
        ],
        fields: [
          ["报文编号", "MEM.005.002"],
          ["方向", "下行 · 票交所 → 所属渠道 MbrId"],
          ["操作人类型", "OT01 场务 / OT02 业务办理渠道"],
          ["机构定位", "MbrId + BrId + BrCd"],
          ["路由方式", "内部本机处理 / 外部定向 Outbox"],
          ["签名", "CdesSgntr"],
          ["业务应答", "无专用应答"],
        ],
      }),
      msgStep({
        id: "branch-unicast-companion-mem002",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.002.002",
        messageName: "机构参与者信息通知（可选联动）",
        messageNumber: 2,
        total: 2,
        badge: "联动报文 02 / 02",
        title: "勾选联动时同事务向全市场广播 MEM.002.002",
        summary:
          "在“业务主体”页勾选「联动广播 MEM.002.002」后，模拟器基于落库后的机构主数据，在同一事务内追加广播一条公开快照给全市场直连渠道。",
        bullets: [
          "贴合真实票交所场务场景：先定向通知所属渠道（MEM.005.002），再向全市场同步公开机构信息（MEM.002.002，接收方 999999）。",
          "联动广播复用落库后的机构主数据，不再重复写入第二次 BRANCH 变更事件。",
          "外部直连渠道按最终回调地址去重扇出 Outbox；未勾选联动时本步骤不生成，仅发送 MEM.005.002。",
        ],
        fields: [
          ["报文编号", "MEM.002.002（可选联动）"],
          ["方向", "下行 · 票交所 → 全市场直连渠道（999999）"],
          ["触发开关", "alsoBroadcastMem002 = true"],
          ["主数据口径", "复用落库后的公开机构字段，不重复写事件"],
          ["去重扇出", "按外部回调 URL 去重登记 Outbox"],
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "通知前",
        status: "机构未登记 / 已登记",
        circulation: null,
        event: "—",
        message: "—",
        note: "所属业务办理渠道须已报备；外部所属渠道须先配置下行回调地址。",
      },
      {
        key: "unicast",
        tone: "current",
        role: "定向同步完成",
        status: "机构与专属账号主数据已更新",
        circulation: null,
        event: "BRANCH · CREATED / UPDATED",
        message: "MEM.005.002",
        connector: "定向下发",
        note: "完整机构主数据、内部账号、交易/托管账号、资金账号与管理员信息已同步。",
      },
      {
        key: "broadcast",
        tone: "planned",
        role: "可选全市场广播",
        status: "全市场公开主数据同步",
        circulation: null,
        event: "—",
        message: "MEM.002.002",
        connector: "联动广播",
        note: "同事务追加 999999 全市场广播，其他直连渠道同步最新公开机构信息。",
      },
    ],
    stateNote:
      "MEM.005.002 负责把机构专属的账户与管理员配置定向下发给所属渠道；需要全市场知晓时，可勾选同事务联动广播 MEM.002.002。",
    rules: {
      description: "定向路由、专属账号与管理员字段、联动广播 MEM.002 和失败分支。",
      failure: {
        title: "失败分支",
        small: "整事务回滚，不发 MEM.005 与联动广播",
        chain: [
          "字段或 down/MEM.005.002.xsd 校验失败",
          "或外部所属渠道未配置回调地址",
          "不写入 sim_branch_participant",
          "不登记定向或广播 Outbox",
        ],
        examples:
          "常见原因：OprTp 不是 OT01/OT02、BrLv 不是 1 位数字、账户号超 32 位或含非法字符、管理员 ID/状态（US01—US04）非法、外部所属渠道缺少下行回调地址。",
      },
      boundary: {
        title: "触达边界",
        text: "MEM.005.002 仅定向发送给机构所属渠道 MbrId；勾选联动后才在同一事务内额外向 999999 广播不含敏感账号和管理员字段的 MEM.002.002。全程不改变票据状态或资金。",
        next: "下一步：机构所属渠道可通过 MEM.006.001 自主发起后续机构信息维护",
      },
      extraRules: [
        {
          title: "操作人类型",
          badge: "OprTp",
          text: "OT01 表示场务操作（业务主体页主动下发默认）；OT02 表示业务办理渠道发起维护（MEM.006.001 自动联动固定填 OT02）。",
        },
        {
          title: "专属字段保护",
          badge: "BrInfElmt",
          text: "BrAcctSvcr 缺省时不覆盖已有系统行号；账号、资金账号和管理员字段仅随 MEM.005 定向下发，不随 MEM.002 全市场公开。",
        },
        {
          title: "同事务一键联动",
          badge: "alsoBroadcastMem002",
          text: "勾选联动广播时，MEM.005 定向下发与 MEM.002 全市场广播同事务提交，任一步失败整体回滚。",
        },
      ],
    },
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.005.002 与模拟器定向下发/联动广播实现整理。",
  };
}

function mem004Flow() {
  return {
    id: "MEM.004",
    code: "MEM.004.002",
    shortCode: "MEM.004",
    label: "机构参与者新原关系通知",
    status: "available",
    level: "进阶",
    summary:
      "场务维护机构参与者承接关系生效后，票交所向目标渠道下发 MEM.004.002。接收渠道保存被承接机构和承接机构的对应关系；建立承接关系不调整票据基本信息和历史行为信息，也不产生票据报文或资金流。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "机构承接关系主数据变化",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票交所仿真",
        tag: "维护承接关系并生成 MEM.004.002",
        shortName: "票交所仿真",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "承",
        role: "业务办理渠道",
        name: "票据系统 · 承接关系接收渠道",
        sub: "渠道 100596 / 100597 / 100000 / 200000",
        tag: "接收并保存承接关系",
        shortName: "接收渠道",
      },
    ],
    steps: [
      internalStep({
        id: "branch-relation-prepare",
        title: "票交所维护机构参与者承接关系",
        summary:
          "场务建立或修改被承接机构与承接机构的对应关系，票交所生成 MEM.004.002 并同步更新本机承接关系主数据。",
        chips: ["承接关系维护", "机构校验", "主数据更新", "生成通知"],
        bullets: [
          "AltrnTp 区分 CC00 新增承接、CC01 变更承接和 CC02 撤销承接；页面提供这三种类型。",
          "OrgnlBrId 为被承接机构参与者代码，CurBrId 为承接机构参与者代码，均为 9 位数字。",
          "被承接机构和承接机构可以属于不同业务办理渠道；AltrnTm 为承接生效日期。",
          "写入 sim_branch_relation，并追加 BUSINESS_ENTITY_EVENT（BRANCH_RELATION · CREATED/UPDATED）。",
        ],
        fields: [
          ["报文编号", "MEM.004.002"],
          ["方向", "下行 · 票交所 → 业务办理渠道"],
          ["变更类型", "CC00 新增 / CC01 变更 / CC02 撤销"],
          ["原机构", "OrgnlBrId，9 位数字"],
          ["承接机构", "CurBrId，9 位数字"],
          ["生效日期", "AltrnTm，yyyy-MM-dd"],
          ["本地落库", "sim_branch_relation"],
          ["变更事件", "BRANCH_RELATION · CREATED / UPDATED"],
        ],
      }),
      msgStep({
        id: "branch-relation-message",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "MEM.004.002",
        messageName: "机构参与者新原关系通知",
        messageNumber: 1,
        total: 1,
        title: "下发机构参与者新原关系通知",
        summary:
          "接收渠道按 XSD 解析 SbstitnInfElmt，并按“原机构 + 承接机构”保存或更新承接关系。",
        bullets: [
          "SbstitnInfElmt 至少一条；同一报文可携带多组承接关系。",
          "建立承接关系后，不调整票据基本信息和历史行为信息，不新增过户行为。",
          "后续下行命中被承接机构时，接收人按承接机构或其所属渠道填写。",
          "内部渠道由模拟器直接完成；外部渠道通过统一回调地址发送并记录发送状态。",
        ],
        fields: [
          ["报文编号", "MEM.004.002"],
          ["方向", "下行 · 票交所 → 业务办理渠道"],
          ["业务对象", "SbstitnInfElmt / OrgnlBrId / CurBrId"],
          ["变更类型", "CC00 新增 / CC01 变更 / CC02 撤销"],
          ["生效日期", "AltrnTm"],
          ["签名", "CdesSgntr，本期为占位签名"],
          ["业务应答", "无专用应答"],
        ],
      }),
    ],
    stateDescription:
      "本流程只维护机构参与者承接关系，不改变票据状态、票据基本信息和历史行为。",
    states: [
      {
        key: "before",
        tone: "before",
        role: "变更前",
        status: "无承接关系 / 已有关系",
        circulation: null,
        event: "—",
        message: "—",
        note: "承接关系可按原机构和承接机构定位；修改时更新生效日期。",
      },
      {
        key: "active",
        tone: "current",
        role: "通知生效",
        status: "承接关系已保存",
        circulation: null,
        event: "BRANCH_RELATION · CREATED / UPDATED",
        message: "MEM.004.002",
        connector: "CC00 新增 / CC01 变更 / CC02 撤销",
        note: "原机构参与者与承接机构参与者形成对应关系。",
      },
    ],
    stateNote:
      "承接关系影响后续报文接收人和机构参与者状态，但本流程不修改票据信息、票据状态或历史行为。",
    rules: {
      description: "承接类型、跨渠道关系、票据不变约束和失败分支。",
      failure: {
        title: "失败分支",
        small: "不保存承接关系",
        chain: [
          "MEM.004.002 字段或 XSD 校验失败",
          "不写入 sim_branch_relation",
          "不生成变更事件",
          "协议失败留痕",
        ],
        examples:
          "常见原因：AltrnTp 非法、OrgnlBrId/CurBrId 不是 9 位数字、AltrnTm 不是合法日期、承接关系已存在但更新失败。",
      },
      boundary: {
        title: "票据不变约束",
        text: "建立承接关系后，不调整票据基本信息和历史行为信息，包括不新增过户行为、不更改历史行为信息；本流程不产生票据报文和资金流。",
        next: "下一步：承接关系参与机构参与者状态和后续报文接收人判断",
      },
      extraRules: [
        {
          title: "跨渠道承接",
          badge: "OrgnlBrId / CurBrId",
          text: "被承接机构和承接机构可以属于不同业务办理渠道；关系以两个 9 位机构参与者代码为稳定键。",
        },
        {
          title: "承接类型",
          badge: "AltrnTp",
          text: "CC00 新增承接关系，CC01 变更承接关系，CC02 撤销承接关系；撤销后关系状态为 REVOKED。",
        },
        {
          title: "主数据同步",
          badge: "BRANCH_RELATION",
          text: "内部渠道和真实下行两种模式都会同步更新本机承接关系并写变更事件。",
        },
      ],
    },
    note: "本流程依据《中国票据业务系统直连接口规范（业务主体分册）》MEM.004.002 和附录1报文清单整理；建立承接关系不调整票据基本信息和历史行为信息。",
  };
}

const PKM_001_FIELDS = [
  ["报文编号", "PKM.001.001"],
  ["方向", "上行 · 业务办理渠道 → 票据业务系统"],
  ["业务办理渠道代码", "MbrId，6 位数字（须与传输头发送方一致）"],
  ["报文标识号", "MsgId/Id，33 位数字（参与者段 000000000）"],
  ["签名", "PtcptSgntr，默认 ENFORCE 策略使用渠道 CCM.013 证书真实验签"],
  ["是否加密", "否，渠道此时还没有系统加密公钥"],
];

const PKM_002_FIELDS = [
  ["报文编号", "PKM.002.001"],
  ["方向", "下行 · 票据业务系统 → 业务办理渠道"],
  ["处理结果码", "成功 F0I002000（安全分册专属） / 失败 F0O100001"],
  ["系统加密公钥", "AnsInf/CPEPk，标准 X.509 SPKI DER HEX（SM2 sm2p256v1）"],
  ["签名", "CdesSgntr，使用与 CCM.013 票交所证书一致的签名私钥真实签名"],
  ["是否加密", "否，系统此时还没有渠道加密公钥"],
];

const PKM_003_FIELDS = [
  ["报文编号", "PKM.003.001"],
  ["方向", "上行 · 业务办理渠道 → 票据业务系统"],
  ["业务办理渠道代码", "MbrId，6 位数字（须与传输头发送方一致）"],
  ["渠道加密公钥", "MbrPk，标准 X.509 SPKI / ASN.1 BIT STRING DER HEX（SM2 sm2p256v1）"],
  ["前置条件", "已完成 PKM.001/002，系统已交付公钥"],
  ["签名", "PtcptSgntr，默认 ENFORCE 策略使用渠道 CCM.013 证书真实验签"],
];

const PKM_003_RECEIPT_FIELDS = [
  ["报文编号", "CIM.001.002"],
  ["方向", "下行 · 票据业务系统 → 业务办理渠道"],
  ["处理码", "R0I000000"],
  ["说明", "渠道加密公钥登记成功"],
  ["关联", "原 PKM.003.001"],
  ["业务含义", "确认登记，不涉及票据状态"],
];

function pkm001Flow() {
  return {
    id: "PKM.001",
    code: "PKM.001.001",
    shortCode: "PKM.001",
    label: "票据业务系统加密公钥申请",
    status: "available",
    level: "入门",
    summary:
      "业务办理渠道向票据业务系统申请系统加密公钥。系统返回真实 SM2 公钥并用系统签名私钥生成 CdesSgntr；渠道验签后导入公钥，作为后续数字信封加封的接收方公钥。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 1,
    businessCase: "SECURITY_KEY",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "渠",
        role: "业务办理渠道",
        name: "票据系统 · 业务办理渠道",
        sub: "MbrId / 渠道代码",
        tag: "发起 PKM.001.001",
        shortName: "业务办理渠道",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票据业务系统仿真",
        tag: "交付系统加密公钥",
        shortName: "票据模拟器",
      },
    ],
    steps: [
      requestStep({
        id: "pkm001-request",
        total: 2,
        code: "PKM.001.001",
        name: "票据业务系统加密公钥申请",
        title: "渠道申请系统加密公钥",
        summary:
          "渠道发送 PKM.001.001，报文只需标识报文本身和业务办理渠道代码。",
        bullets: [
          "此时渠道还没有系统加密公钥，因此 PKM.001 必须明文发送，不能做数字信封。",
          "默认 ENFORCE 策略下，系统按该渠道已绑定的 CCM.013 证书公钥对 MainBody 做真实 SM2/SM3 裸签验签。",
          "同一渠道重试时使用新的 MsgId，避免触发全局报文幂等拒绝。",
        ],
        fields: PKM_001_FIELDS,
      }),
      internalStep({
        id: "pkm001-internal",
        title: "系统生成/加载 SM2 密钥并签名",
        summary:
          "模拟器从 runtime-keys 加载系统加密密钥对与票交所证书签名私钥，生成 PKM.002 并对 MainBody 做 SM2/SM3 签名。",
        bullets: [
          "系统加密密钥对在首次启动时真实生成，私钥保存为 PKCS#8。",
          "CPEPk 返回标准 X.509 SPKI DER HEX（sm2p256v1），渠道可直接按 X.509 公钥解析。",
          "CdesSgntr 使用与 CCM.013 票交所证书匹配的私钥生成真实 SM2 签名 Base64。",
        ],
        fields: [
          ["密钥算法", "SM2 / sm2p256v1"],
          ["密钥目录", "runtime-keys/"],
          ["签名算法", "SM3withSM2"],
        ],
        chips: ["SM2 密钥", "PKCS#8", "真实签名"],
      }),
      msgStep({
        id: "pkm001-response",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "initiator",
        messageCode: "PKM.002.001",
        messageName: "票据业务系统加密公钥申请应答",
        messageNumber: 2,
        total: 2,
        title: "返回系统加密公钥",
        summary:
          "系统返回 PKM.002.001，携带系统加密公钥和真实签名；渠道验签后导入。",
        bullets: [
          "成功时 AnsInf/CPEPk 必填；失败时不返回 AnsInf。",
          "PKM.002 必须明文，因为系统还没有渠道加密公钥。",
          "处理后写入 SYSTEM_DELIVERY 状态，作为 PKM.003 的前置条件。",
        ],
        fields: PKM_002_FIELDS,
      }),
    ],
    stateTitle: "密钥交付状态",
    stateDescription:
      "本流程不改变票据状态，只记录渠道已成功取得票据业务系统加密公钥。",
    states: [
      {
        key: "system-delivered",
        tone: "current",
        role: "票据业务系统",
        status: "系统公钥已交付",
        circulation: null,
        event: "SYSTEM_DELIVERY",
        message: "PKM.002.001",
        note: "渠道可继续发送 PKM.003 登记自己的加密公钥。",
      },
    ],
    stateNote:
      "SYSTEM_DELIVERY 是渠道级状态，不是渠道公钥；渠道公钥在 PKM.003 中登记。",
    rules: {
      description:
        "密钥引导报文、签名、明文约束和交付状态的边界。",
      failure: {
        title: "申请失败",
        small: "不写入系统公钥交付",
        chain: ["PKM.001.001", "参数/报文校验失败", "PKM.002.001 失败", "无 AnsInf"],
        examples:
          "MbrId 缺失、报文 XSD 不合法、报文头摘要不匹配等，都会在进入处理器前失败或返回失败应答。",
      },
      boundary: {
        title: "为什么 PKM.001/002 不加密",
        text:
          "渠道此时没有系统加密公钥，系统此时没有渠道加密公钥，双方不具备数字信封条件。因此引导阶段只做明文 + 签名。",
        next: "下一步：PKM.003 登记渠道公钥",
      },
      extraRules: [
        {
          title: "真实 SM2 密钥",
          badge: "SM2",
          text:
            "系统加密/签名密钥对由 Sm2KeyService 真实生成，私钥写入 runtime-keys，页面可查看公钥和 PKCS#8 私钥。",
        },
      ],
    },
  };
}

function pkm003Flow() {
  return {
    id: "PKM.003",
    code: "PKM.003.001",
    shortCode: "PKM.003",
    label: "业务办理渠道加密公钥登记",
    status: "available",
    level: "入门",
    summary:
      "业务办理渠道登记自己的 SM2 加密公钥。票据业务系统校验前置状态和曲线点后保存为 CHANNEL 版本，并返回 CIM.001.002 通用业务确认。",
    messageCount: 2,
    partyCount: 2,
    stateChangeCount: 1,
    businessCase: "SECURITY_KEY",
    parties: [
      {
        key: "initiator",
        tone: "initiator",
        glyph: "渠",
        role: "业务办理渠道",
        name: "票据系统 · 业务办理渠道",
        sub: "MbrId / 渠道代码",
        tag: "发起 PKM.003.001",
        shortName: "业务办理渠道",
      },
      {
        ...SIMULATOR_PARTY,
        role: "票据业务系统仿真",
        tag: "校验并登记渠道公钥",
        shortName: "票据模拟器",
      },
    ],
    steps: [
      requestStep({
        id: "pkm003-request",
        total: 2,
        code: "PKM.003.001",
        name: "业务办理渠道加密公钥登记申请",
        title: "渠道登记自己的加密公钥",
        summary:
          "渠道把 MbrPk 发给票据业务系统，MbrPk 是渠道 SM2 加密公钥的 HEX。",
        bullets: [
          "必须已完成 PKM.001/002，否则返回失败确认。",
          "MbrPk 必须为标准 DER 编码的 SM2 公钥 HEX（X.509 SPKI 或 ASN.1 BIT STRING），点位在 sm2p256v1 曲线上；不接受裸点坐标或 Base64。",
          "相同公钥重复登记幂等；不同公钥会归档旧版本并生成新版本。",
        ],
        fields: PKM_003_FIELDS,
      }),
      internalStep({
        id: "pkm003-internal",
        title: "校验前置状态并导入渠道公钥",
        summary:
          "模拟器检查 SYSTEM_DELIVERY，再校验 MbrPk 曲线点，最后按版本写入 sim_security_key。",
        bullets: [
          "前置状态：同一 MbrId 必须已有 SYSTEM_DELIVERY/ACTIVE。",
          "相同公钥不新增版本；不同公钥先把旧版本置 ARCHIVED。",
          "渠道公钥用于后续下行数字信封，本期只保存、不做实际加封。",
        ],
        fields: [
          ["校验方式", "SM2 曲线点校验"],
          ["状态表", "sim_security_key"],
          ["版本策略", "相同公钥幂等，不同公钥版本 +1"],
        ],
        chips: ["前置校验", "曲线校验", "版本管理"],
      }),
      receiptStep({
        id: "pkm003-receipt",
        total: 2,
        title: "返回通用业务确认",
        summary:
          "票据业务系统返回 CIM.001.002，确认渠道加密公钥登记成功。",
        bullets: [
          "失败时返回失败处理码，不写 CHANNEL 记录。",
          "确认报文不含渠道公钥，公钥以 PKM.003 请求为准。",
        ],
        fields: PKM_003_RECEIPT_FIELDS,
      }),
    ],
    stateTitle: "密钥登记状态",
    stateDescription:
      "本流程不改变票据状态，只记录渠道在系统侧登记了哪个版本的加密公钥。",
    states: [
      {
        key: "channel-registered",
        tone: "current",
        role: "票据业务系统",
        status: "渠道公钥已登记",
        circulation: null,
        event: "CHANNEL",
        message: "PKM.003.001",
        note: "渠道可使用该公钥接收后续加密下行。",
      },
    ],
    stateNote:
      "CHANNEL 才是渠道自己的加密公钥；SYSTEM_DELIVERY 是系统公钥交付状态。",
    rules: {
      description:
        "前置状态、SM2 公钥合法性、版本管理和确认报文的边界。",
      failure: {
        title: "登记失败",
        small: "不写入 CHANNEL 记录",
        chain: ["PKM.003.001", "前置/曲线校验失败", "CIM.001.002 失败", "无渠道公钥"],
        examples:
          "未完成 PKM.001、MbrPk 不是合法 SM2 曲线点、报文 XSD 非法等都会返回失败确认。",
      },
      boundary: {
        title: "登记成功不等于票据业务成功",
        text:
          "CIM.001.002 只确认公钥登记完成，不改变任何票据状态；后续业务报文仍需按各自规则处理。",
        next: "回到 PKM.001 查看系统公钥交付",
      },
      extraRules: [
        {
          title: "当前与历史版本",
          badge: "Version",
          text:
            "安全控制页点击渠道公钥可查看当前和历史版本；ACTIVE 为有效，ARCHIVED 为已归档。",
        },
      ],
    },
  };
}

const PKM_004_FIELDS = [
  ["报文编号", "PKM.004.001"],
  ["方向", "下行 · 票据业务系统 → 业务办理渠道（全市场广播 999999 或单渠道点对点补发）"],
  ["新加密公钥", "PukCpeEnc，标准 X.509 SPKI DER HEX（SM2 sm2p256v1）"],
  ["报文标识号", "MsgId/Id，33 位票交所下行报文标识号"],
  ["签名", "CdesSgntr，使用与 CCM.013 票交所证书同源的签名私钥生成真实 SM2 裸签"],
  ["是否加密", "否，明文 + 签名下发"],
];

function pkm004Flow() {
  return {
    id: "PKM.004",
    code: "PKM.004.001",
    shortCode: "PKM.004",
    label: "票据业务系统密钥更新广播",
    status: "available",
    level: "入门",
    summary:
      "票据业务系统轮换生成新的 SM2 加密密钥对并归档旧密钥，通过 PKM.004.001 向全市场（999999）广播或向单个渠道点对点补发新系统加密公钥，支持新旧密钥共存期平滑切换。",
    messageCount: 1,
    partyCount: 2,
    stateChangeCount: 1,
    businessCase: "SECURITY_KEY",
    parties: [
      {
        ...SIMULATOR_PARTY,
        role: "票据业务系统仿真",
        tag: "轮换并下发 PKM.004.001",
        shortName: "票据模拟器",
      },
      {
        key: "receiver",
        tone: "receiver",
        glyph: "渠",
        role: "业务办理渠道",
        name: "全市场渠道（999999）或指定渠道",
        sub: "广播 999999 / 点对点补发",
        tag: "验签并导入新系统公钥",
        shortName: "业务办理渠道",
      },
    ],
    steps: [
      internalStep({
        id: "pkm004-rotate",
        title: "轮换系统加密密钥并归档旧密钥",
        summary:
          "票据业务系统将当前加密密钥对归档至 system-encryption-previous，生成新的 SM2（sm2p256v1）加密密钥对生效；点对点补发模式可直接沿用当前密钥。",
        bullets: [
          "新旧密钥支持共存期，归档旧公钥仍可在安全控制页查看与核对。",
          "点对点补发（SINGLE）默认沿用当前生效公钥，不重复轮换密钥。",
          "使用与 CCM.013 同源的票交所证书私钥对 MainBody 生成 CdesSgntr 裸签。",
        ],
        fields: [
          ["新密钥文件", "runtime-keys/system-encryption.pk8/.x509"],
          ["归档旧密钥", "runtime-keys/system-encryption-previous.pk8/.x509"],
          ["签名算法", "SM3withSM2（CdesSgntr 裸签）"],
        ],
        chips: ["密钥轮换", "旧密钥归档", "新旧共存"],
      }),
      msgStep({
        id: "pkm004-broadcast",
        tone: "down",
        direction: "下行",
        from: "simulator",
        to: "receiver",
        messageCode: "PKM.004.001",
        messageName: "票据业务系统密钥更新广播报文",
        messageNumber: 1,
        total: 1,
        title: "广播或点对点下发新系统加密公钥",
        summary:
          "票据业务系统发送 PKM.004.001 携带新加密公钥 PukCpeEnc 和 CdesSgntr；渠道验签通过后导入保存新系统加密公钥。",
        bullets: [
          "全市场广播时报文头接收方固定为 999999，按去重外部回调地址扇出下行任务。",
          "点对点补发时报文头接收方为目标 6 位渠道，适用于渠道错过广播后的补偿更新。",
          "下发后同步更新相关渠道的 SYSTEM_DELIVERY 版本记录，历史版本自动归档。",
        ],
        fields: PKM_004_FIELDS,
      }),
    ],
    stateTitle: "系统公钥更新状态",
    stateDescription:
      "本流程不改变票据状态，用于轮换系统加密公钥并推进渠道侧 SYSTEM_DELIVERY 版本。",
    states: [
      {
        key: "system-key-rotated",
        tone: "current",
        role: "票据业务系统",
        status: "新系统公钥生效 / 旧密钥已归档",
        circulation: null,
        event: "SYSTEM_DELIVERY",
        message: "PKM.004.001",
        note: "渠道验签后切换为新公钥，新旧密钥共存期内可点对点补发。",
      },
    ],
    stateNote:
      "PKM.004.001 仅更新系统加密公钥，不影响渠道自身加密公钥（PKM.003）及数字证书（CCM.013）。",
    rules: {
      description:
        "广播与点对点补发、新旧密钥归档共存及前置校验边界。",
      failure: {
        title: "前置校验拒绝",
        small: "未轮换密钥、不生成报文",
        chain: ["安全控制页发起", "目标渠道/回调地址校验失败", "拒绝发起", "磁盘密钥保持不变"],
        examples:
          "广播模式误填单一渠道、点对点目标渠道未登记或外部渠道未配置下行回调地址时直接拒绝且不轮换系统密钥。",
      },
      boundary: {
        title: "广播与点对点补发双入口",
        text:
          "按安全控制分册 V1.4 §4.3，渠道端必须同时支持全市场广播（999999）和共存期内旧密钥解密后触发的点对点补发（SINGLE）。",
        next: "回到 PKM.001 查看系统公钥申请",
      },
      extraRules: [
        {
          title: "安全控制页发起入口",
          badge: "PKM.004",
          text:
            "在“仿真控制 → 安全控制”页面点击 PKM.004 卡片即可选择全市场广播或单渠道点对点补发，并控制是否轮换系统加密密钥。",
        },
      ],
    },
  };
}

const PAM_PARTIES = (requestCode) => [
  {
    key: "initiator",
    tone: "initiator",
    glyph: "企",
    role: "发起渠道",
    name: "票据系统 · 企业业务办理渠道",
    sub: "渠道 100000 / 企业 91310000MA1K3A001X",
    tag: `发起 ${requestCode}`,
    shortName: "发起渠道",
  },
  {
    ...SIMULATOR_PARTY,
    role: "票交所仿真",
    tag: "校验并维护主动管理账户",
    shortName: "票交所仿真",
  },
  {
    key: "receiver",
    tone: "receiver",
    glyph: "通",
    role: "通知接收渠道",
    name: "企业及账户所属业务办理渠道",
    sub: "企业归属渠道 + 各主动管理账户渠道",
    tag: "接收 PAM.004.001 通知",
    shortName: "通知接收渠道",
  },
];

function pam004NoticeStep({ id, title, summary, bullets }) {
  return msgStep({
    id,
    tone: "down",
    direction: "下行",
    from: "simulator",
    to: "receiver",
    messageCode: "PAM.004.001",
    messageName: "主动管理通知",
    messageNumber: 3,
    total: 3,
    title,
    summary,
    bullets,
    fields: [
      ["报文编号", "PAM.004.001"],
      ["方向", "下行 · 票交所 → 企业及账户所属渠道"],
      ["客户信息", "CorpAttr（Name / SocCode）"],
      ["账户清单", "AcmtAcctInfo/AcctInf（AcmtAcctTp / Acct / DistTp / AcctSts）"],
      ["受限权限", "AcctGrantInfs（如 CG00 或 CG01|CG02）"],
      ["登记机构", "PrpserDate / PrpserUser / PrpserBrId（9 位参与者代码）"],
    ],
  });
}

function pam001Flow() {
  return {
    id: "PAM.001",
    code: "PAM.001.001",
    shortCode: "PAM.001",
    relatedCodes: ["PAM.004.001"],
    label: "主动管理申请",
    status: "available",
    level: "进阶",
    summary:
      "企业通过业务办理渠道发起账户主动管理申请，支持主办账户（AcmtAcctTp=1，仅限 DT02 银行结算账户）开通、变更与关闭，以及普通账户（AcmtAcctTp=2）新增与删除。票交所校验企业报备与账户约束后更新主动管理账户主数据，向发起渠道回 CIM.001.002，并向企业及涉及账户所属渠道下发 PAM.004.001 主动管理通知。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "主动管理账户状态变化",
    stateDescription:
      "本流程只变更企业项下的主动管理账户状态（sim_active_management_account），不改变票据状态，也不产生资金清算。",
    parties: PAM_PARTIES("PAM.001.001"),
    steps: [
      requestStep({
        id: "pam001-request",
        total: 3,
        code: "PAM.001.001",
        name: "主动管理申请",
        title: "提交主动管理账户申请",
        summary:
          "发起渠道提交业务操作类型、账户类型、识别类型、企业信息及待办理的主动管理账户清单。",
        bullets: [
          "AcmtBizInfo 声明 AcmtOperTp（1 开通/新增、2 变更主办账户、3 关闭/删除）、AcmtAcctTp（1 主办账户、2 普通账户）和 DistTp（DT01 票据账户 / DT02 银行结算账户）。",
          "主办账户只能为 DT02 银行结算账户且单笔报文只能填报 1 个 AcmtAcctInfo；变更主办账户（AcmtOperTp=2）时必须携带 AcmtAcctInfoNew。",
          "普通账户只支持新增（1）或删除（3），同一报文内 DistTp+Acct 不可重复，且要求企业已开通主办账户。",
          "须在营业阶段与日间业务窗口内发起，PtcptSgntr 按业务主体规则做结构占位。",
        ],
        fields: [
          ["报文编号", "PAM.001.001"],
          ["方向", "上行 · 发起渠道 → 票交所"],
          ["操作类型", "AcmtOperTp：1 开通/新增 · 2 变更 · 3 关闭/删除"],
          ["账户类型", "AcmtAcctTp：1 主办账户 · 2 普通账户"],
          ["识别类型", "DistTp：DT01 票据账户 / DT02 银行结算账户"],
          ["账户节点", "AcmtAcctInfo（AppBrId / AcctNm / Acct / OpenBrId）"],
          ["新主办账户", "AcmtAcctInfoNew（仅 AcmtAcctTp=1 且 AcmtOperTp=2）"],
          ["登记信息", "PrpserInfo（PrpserUser / PrpserBrId）"],
        ],
      }),
      internalStep({
        id: "pam001-apply",
        title: "校验企业与主动管理规则并更新账户名单",
        summary:
          "模拟器在同一事务内校验企业报备状态、主办/普通账户约束，更新 sim_active_management_account 并写入主数据变更事件。",
        chips: [
          "营业窗口",
          "企业准入",
          "主办/普通校验",
          "账户落库",
          "变更事件",
          "构造 PAM004",
        ],
        bullets: [
          "主办账户开通：若已有生效主办账户返回 PRIMARY_ACCOUNT_ALREADY_EXISTS；支持将历史普通账户升格为主办账户，默认受限权限置为 CG00。",
          "主办账户变更：停用原主办账户（AcctSts=0、清空权限）并启用 AcmtAcctInfoNew，可复写已有普通账户为主办账户。",
          "主办账户关闭：若企业项下仍存在生效普通账户，返回 ORDINARY_ACCOUNTS_STILL_ACTIVE 拒绝关闭。",
          "普通账户新增/删除：企业未开通主办账户返回 ACTIVE_MANAGEMENT_NOT_OPEN；重复新增或删除不存在账户分别报错。",
          "落库 sim_active_management_account 并写入 sim_business_entity_event（ACTIVE_MANAGEMENT · UPDATED）。",
        ],
        fields: [
          ["主数据表", "sim_active_management_account"],
          ["账户状态", "1 有效 / 0 停用"],
          ["默认权限", "CG00（停用/删除时清空）"],
          ["变更事件", "ACTIVE_MANAGEMENT · UPDATED"],
          ["票据状态", "不涉及"],
          ["资金清算", "不涉及"],
        ],
      }),
      receiptStep({
        id: "pam001-receipt",
        total: 3,
        messageNumber: 2,
        title: "返回主动管理申请确认",
        summary:
          "票交所向发起渠道返回 CIM.001.002 通用业务确认，反馈申请成功或业务校验失败原因。",
        bullets: [
          "成功：PrcCd=R0I000000，Note 返回“主动管理账户处理成功”。",
          "失败：PrcCd=R0O100001，原报文标记 REJECTED，不写入账户变更且不生成 PAM.004.001。",
          "确认报文按发起渠道路由；内部虚拟渠道本地完成，外部渠道进入下行 Outbox。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 发起渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["关联报文", "PAM.001.001"],
        ],
      }),
      pam004NoticeStep({
        id: "pam001-pam004",
        title: "下发主动管理状态通知",
        summary:
          "票交所汇总该企业当前全部有效主动管理账户及本次停用/删除的账户，向企业渠道和各账户所属渠道下发 PAM.004.001。",
        bullets: [
          "通知范围自动聚合企业归属渠道及全部涉及账户的 AppBrId，跨渠道账户各自收到一份 PAM.004.001。",
          "关闭主办账户或删除普通账户时，报文仍携带本次停用账户（AcctSts=0），确保满足 PAM.004.001 下行 XSD 的 AcctInf 至少一条约束。",
          "PrpserBrId 自动规范为 9 位机构参与者代码，避免 6 位渠道号触发 XSD 校验失败。",
          "前端可在「业务主体 → 企业详情 → 主动管理账户（PAM）」查看最新账户列表与状态。",
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "申请前",
        status: "未开通 / 已开通主动管理",
        circulation: null,
        event: "—",
        message: "—",
        note: "企业须先通过 MEM.007 完成报备，才可办理主办账户和普通账户。",
      },
      {
        key: "active",
        tone: "current",
        role: "生效中",
        status: "账户有效（AcctSts=1）",
        circulation: null,
        event: "主动管理账户更新",
        message: "PAM.001 + PAM.004",
        connector: "开通 / 变更",
        note: "主办账户或普通账户生效，默认受限权限 CG00，并通过 PAM.004 通知各相关渠道。",
      },
      {
        key: "closed",
        tone: "planned",
        role: "关闭 / 删除",
        status: "账户停用（AcctSts=0）",
        circulation: null,
        event: "主动管理账户停用",
        message: "PAM.001 + PAM.004",
        connector: "关闭 / 删除",
        note: "关闭主办账户前须先删除全部普通账户；PAM.004 仍会携带停用账户快照。",
      },
    ],
    stateNote:
      "主动管理账户属于业务主体域主数据，只记录主办/普通账户名单、状态和权限，不改变票据状态或资金流。",
    rules: {
      description: "主办与普通账户操作约束、关闭前置条件、PAM.004 通知范围和失败分支。",
      failure: {
        title: "失败分支",
        small: "不更新主动管理账户",
        chain: [
          "PAM.001.001 规则校验失败",
          "不写入 sim_active_management_account",
          "原报文标记 REJECTED",
          "CIM.001.002 返回 R0O100001（无 PAM.004）",
        ],
        examples:
          "常见原因：主办账户 DistTp 非 DT02、主办账户已存在、变更缺少 AcmtAcctInfoNew、仍有生效普通账户时关闭主办账户、未开通主办账户即新增普通账户。",
      },
      boundary: {
        title: "触达边界",
        text: "确认报文 CIM.001.002 仅发给发起渠道；状态通知 PAM.004.001 按企业归属渠道与账户所属渠道去重后分别下发，不触发票据报文。",
        next: "下一步：可通过 PAM.002 维护客户/账户名称，或通过 PAM.003 维护账户受限权限",
      },
    },
    extraRules: [
      {
        title: "主办账户升格与唯一性",
        badge: "AcmtAcctTp=1",
        text: "每家企业同时只能有一个生效主办账户且必须为 DT02 银行结算账户；开通或变更时若新账号已是普通账户，会自动升格为主办账户。",
      },
      {
        title: "停用账户保留通知",
        badge: "PAM.004 XSD",
        text: "关闭主办账户或删除普通账户后，即使企业已无其他生效主动管理账户，PAM.004.001 仍会携带本次 AcctSts=0 的停用记录满足下行 Schema 约束。",
      },
      {
        title: "签名与联调入口",
        badge: "仿真边界",
        text: "与 MEM 一致，PAM 报文签名节点仅作结构占位；除外部直连上送外，后端提供 /api/dev/active-management-sample 联调样例。",
      },
    ],
    note: FLOW_NOTE,
  };
}

function pam002Flow() {
  return {
    id: "PAM.002",
    code: "PAM.002.001",
    shortCode: "PAM.002",
    relatedCodes: ["PAM.004.001"],
    label: "主动管理维护申请",
    status: "available",
    level: "进阶",
    summary:
      "企业已开通主动管理服务后，通过 PAM.002.001 维护企业客户名称（MdfTp=1）或主动管理账户名称（MdfTp=2）。票交所校验企业及目标账户有效状态后同步更新主数据，向发起渠道返回 CIM.001.002，并下发携带最新名称的 PAM.004.001 主动管理通知。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "主动管理信息维护变化",
    stateDescription:
      "本流程按 MdfTp 更新企业客户名称或主动管理账户名称，并通过 PAM.004.001 同步给相关渠道。",
    parties: PAM_PARTIES("PAM.002.001"),
    steps: [
      requestStep({
        id: "pam002-request",
        total: 3,
        code: "PAM.002.001",
        name: "主动管理维护申请",
        title: "提交客户名或账户名维护申请",
        summary:
          "发起渠道提交维护类型 MdfTp，按需携带 CorpAttr（客户名称）或 AcmtAcctInfo（账户名称）。",
        bullets: [
          "MdfTp=1（客户名称维护）：按 AcmtAcctInfo/AppBrId（缺失时回退报文发送渠道）+ CorpAttr/SocCode 定位企业并更新 Name。",
          "MdfTp=2（账户名称维护）：按 AppBrId + DistTp（缺失时默认 DT02）+ Acct 定位有效主动管理账户并更新 AcctNm。",
          "须在营业阶段与日间业务窗口内发起。",
        ],
        fields: [
          ["报文编号", "PAM.002.001"],
          ["方向", "上行 · 发起渠道 → 票交所"],
          ["维护类型", "AcmtBizInfo/MdfTp：1 客户名称 · 2 账户名称"],
          ["识别类型", "AcmtBizInfo/DistTp（可选，账户维护缺省 DT02）"],
          ["客户信息", "CorpAttr（Name / SocCode）"],
          ["账户信息", "AcmtAcctInfo（AppBrId / AcctNm / Acct / OpenBrId）"],
          ["登记信息", "PrpserInfo（PrpserUser / PrpserBrId）"],
        ],
      }),
      internalStep({
        id: "pam002-apply",
        title: "校验企业与账户有效性并更新名称",
        summary:
          "模拟器定位所属渠道的企业客户或主动管理账户，校验通过后在同一事务内落库并准备 PAM.004.001。",
        chips: [
          "渠道定位",
          "MdfTp 分派",
          "企业/账户校验",
          "名称更新",
          "构造 PAM004",
        ],
        bullets: [
          "MdfTp=1：优先使用 AcmtAcctInfo/AppBrId，未提供时使用上行报文发送渠道，不再硬编码机构 A，兼容动态报备渠道。",
          "MdfTp=2：若目标账户不存在或 AcctSts≠1，抛出 ACTIVE_MANAGEMENT_ACCOUNT_NOT_FOUND。",
          "MdfTp 非 1/2 时抛出 ACTIVE_MANAGEMENT_MAINTENANCE_TYPE_INVALID。",
          "按维护类型更新 sim_enterprise_customer.customer_name 或 sim_active_management_account.account_name。",
        ],
        fields: [
          ["客户名称表", "sim_enterprise_customer（MdfTp=1）"],
          ["账户名称表", "sim_active_management_account（MdfTp=2）"],
          ["前置要求", "企业已报备；MdfTp=2 要求账户 AcctSts=1"],
          ["票据状态", "不涉及"],
        ],
      }),
      receiptStep({
        id: "pam002-receipt",
        total: 3,
        messageNumber: 2,
        title: "返回主动管理维护确认",
        summary:
          "票交所向发起渠道返回 CIM.001.002 通用业务确认，确认信息维护完成或返回失败码。",
        bullets: [
          "成功：PrcCd=R0I000000，Note 返回“主动管理信息维护成功”。",
          "失败：PrcCd=R0O100001，原报文标记 REJECTED，不更新名称且不下发 PAM.004.001。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 发起渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["关联报文", "PAM.002.001"],
        ],
      }),
      pam004NoticeStep({
        id: "pam002-pam004",
        title: "下发更新后的主动管理通知",
        summary:
          "当企业存在有效主动管理账户时，票交所下发 PAM.004.001，同步最新企业名称或账户名称。",
        bullets: [
          "CorpAttr/Name 与 AcctInf/AcctNm 均取本次更新后的最新主数据。",
          "按企业归属渠道及有效账户所属渠道分别下发，外部渠道走下行 Outbox 回调。",
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "维护前",
        status: "原客户名 / 原账户名",
        circulation: null,
        event: "—",
        message: "—",
        note: "企业已报备，维护账户名时目标账户须处于有效状态（AcctSts=1）。",
      },
      {
        key: "updated",
        tone: "current",
        role: "维护完成",
        status: "名称已更新并通知",
        circulation: null,
        event: "主数据名称更新",
        message: "PAM.002 + PAM.004",
        connector: "客户名 / 账户名",
        note: "企业名称或主动管理账户名称已落库，相关渠道通过 PAM.004.001 获取最新快照。",
      },
    ],
    stateNote:
      "PAM.002 只修改企业客户名称或主动管理账户名称，不改变主办/普通账户角色、账户状态和受限权限。",
    rules: {
      description: "维护类型区分、动态渠道定位、前置有效性与失败分支。",
      failure: {
        title: "失败分支",
        small: "不修改任何名称",
        chain: [
          "PAM.002.001 校验失败",
          "不更新企业或账户名称",
          "原报文标记 REJECTED",
          "CIM.001.002 返回 R0O100001",
        ],
        examples:
          "常见原因：MdfTp 非 1/2、企业未在对应渠道报备、MdfTp=2 目标账户未开通主动管理或已停用。",
      },
      boundary: {
        title: "触达边界",
        text: "CIM.001.002 仅回执发起渠道；PAM.004.001 覆盖企业渠道和全部有效主动管理账户渠道；不联动修改历史票据票面名称。",
        next: "下一步：可通过 PAM.003 维护账户受限权限，或在业务主体页查看更新结果",
      },
    },
    extraRules: [
      {
        title: "维护类型",
        badge: "MdfTp",
        text: "1 表示客户名称维护（更新 sim_enterprise_customer.customer_name）；2 表示账户名称维护（更新 sim_active_management_account.account_name）。",
      },
      {
        title: "联调样例",
        badge: "Dev API",
        text: "后端提供 /api/dev/active-management-maintenance-sample，可快速验证 MdfTp=1 客户名维护与 PAM.004 下发。",
      },
    ],
    note: FLOW_NOTE,
  };
}

function pam003Flow() {
  return {
    id: "PAM.003",
    code: "PAM.003.001",
    shortCode: "PAM.003",
    relatedCodes: ["PAM.004.001"],
    label: "主动管理权限维护申请",
    status: "available",
    level: "进阶",
    summary:
      "企业对已开通主动管理的账户维护受限权限清单（AcctGrantInfs）。票交所校验账户处于有效状态且 CG00 不与其他受限权限混用后，更新账户受限权限，向发起渠道返回 CIM.001.002，并向相关渠道下发 PAM.004.001 同步最新权限。",
    messageCount: 3,
    partyCount: 3,
    stateChangeCount: 1,
    stateChangeLabel: "次主数据变更",
    stateTitle: "主动管理受限权限变化",
    stateDescription:
      "本流程更新指定主动管理账户的受限权限清单（grant_permissions），并通过 PAM.004.001 通知相关渠道。",
    parties: PAM_PARTIES("PAM.003.001"),
    steps: [
      requestStep({
        id: "pam003-request",
        total: 3,
        code: "PAM.003.001",
        name: "主动管理权限维护申请",
        title: "提交账户受限权限清单",
        summary:
          "发起渠道指定企业、识别类型、目标主动管理账户以及新的受限权限清单 AcctGrantInfs。",
        bullets: [
          "AcctGrantInfs 遵循 XSD 模式 CG(0[0-9]|1[0-3])(\\|CG(0[0-9]|1[0-3]))*，多个受限权限以竖线 | 分隔。",
          "CG00 表示无受限权限，不得与其他 CG01–CG13 受限权限同时出现。",
          "须在营业阶段与日间业务窗口内发起。",
        ],
        fields: [
          ["报文编号", "PAM.003.001"],
          ["方向", "上行 · 发起渠道 → 票交所"],
          ["识别类型", "AcmtBizInfo/DistTp：DT01 / DT02"],
          ["客户信息", "CorpAttr（Name / SocCode）"],
          ["目标账户", "AcmtAcctInfo（AppBrId / AcctNm / Acct / OpenBrId）"],
          ["权限清单", "AcctGrantInfs（如 CG00 或 CG01|CG02|CG05）"],
          ["登记信息", "PrpserInfo（PrpserUser / PrpserBrId）"],
        ],
      }),
      internalStep({
        id: "pam003-apply",
        title: "校验账户状态与权限互斥并落库",
        summary:
          "模拟器校验企业及目标账户有效状态、检查 CG00 互斥规则，更新 sim_active_management_account.grant_permissions。",
        chips: [
          "企业准入",
          "账户有效校验",
          "CG00 互斥校验",
          "权限更新",
          "构造 PAM004",
        ],
        bullets: [
          "按 AppBrId + DistTp + Acct 查找主动管理账户，未找到或 AcctSts≠1 返回 ACTIVE_MANAGEMENT_ACCOUNT_NOT_FOUND。",
          "若 AcctGrantInfs 同时包含 CG00 和 | 分隔符，返回 ACCOUNT_PERMISSION_CONFLICT。",
          "更新 sim_active_management_account.grant_permissions，并在同一事务内准备 PAM.004.001。",
        ],
        fields: [
          ["主数据表", "sim_active_management_account"],
          ["更新字段", "grant_permissions"],
          ["互斥约束", "CG00 不可与其他 CG01–CG13 共存"],
          ["当前边界", "落库并同步 PAM.004/前端，暂不拦截 NES 交易"],
        ],
      }),
      receiptStep({
        id: "pam003-receipt",
        total: 3,
        messageNumber: 2,
        title: "返回权限维护确认",
        summary:
          "票交所向发起渠道返回 CIM.001.002 通用业务确认，确认权限维护成功或返回业务拒绝码。",
        bullets: [
          "成功：PrcCd=R0I000000，Note 返回“主动管理权限维护成功”。",
          "失败：PrcCd=R0O100001，原报文标记 REJECTED，不改动原权限清单。",
        ],
        fields: [
          ["报文编号", "CIM.001.002"],
          ["方向", "下行 · 票交所 → 发起渠道"],
          ["成功处理码", "R0I000000"],
          ["失败处理码", "R0O100001"],
          ["关联报文", "PAM.003.001"],
        ],
      }),
      pam004NoticeStep({
        id: "pam003-pam004",
        title: "下发最新权限的主动管理通知",
        summary:
          "票交所向企业及各主动管理账户所属渠道下发 PAM.004.001，在 AcctInf/AcctGrantInfs 中携带最新受限权限清单。",
        bullets: [
          "各相关渠道可依据 PAM.004.001 刷新本地主动管理账户权限配置。",
          "前端可在「业务主体 → 企业详情 → 主动管理账户（PAM）」直接查看每个账户当前的权限值。",
        ],
      }),
    ],
    states: [
      {
        key: "before",
        tone: "before",
        role: "维护前",
        status: "原受限权限（默认 CG00）",
        circulation: null,
        event: "—",
        message: "—",
        note: "账户新开通主动管理时，默认受限权限为 CG00（无受限）。",
      },
      {
        key: "updated",
        tone: "current",
        role: "权限生效",
        status: "新权限清单已落库并通知",
        circulation: null,
        event: "受限权限更新",
        message: "PAM.003 + PAM.004",
        connector: "权限覆盖更新",
        note: "新受限权限以全量覆盖方式写入，并通过 PAM.004.001 同步至相关渠道。",
      },
    ],
    stateNote:
      "AcctGrantInfs 按全量覆盖更新；当前模拟器完成权限登记、PAM.004 通知和业务主体页展示，未在 NES 票据交易入口做权限拦截。",
    rules: {
      description: "权限编码格式、CG00 互斥规则、当前仿真边界和失败分支。",
      failure: {
        title: "失败分支",
        small: "保持原权限不变",
        chain: [
          "PAM.003.001 格式或互斥校验失败",
          "不修改 grant_permissions",
          "原报文标记 REJECTED",
          "CIM.001.002 返回 R0O100001",
        ],
        examples:
          "常见原因：AcctGrantInfs 不符合 CG00–CG13 格式、CG00 与其他权限混用（ACCOUNT_PERMISSION_CONFLICT）、目标账户未开通主动管理或已停用。",
      },
      boundary: {
        title: "触达与拦截边界",
        text: "权限变更通过 PAM.004.001 通知企业及账户所属渠道，但模拟器当前未在 NES 出票/背书/贴现等交易入口按 AcctGrantInfs 拦截业务。",
        next: "可在「业务主体」页选中企业，查看主动管理账户（PAM）的最新权限清单",
      },
    },
    extraRules: [
      {
        title: "权限清单格式",
        badge: "AcctGrantInfs",
        text: "单个或多个权限码以 | 连接，范围 CG00 至 CG13；CG00 代表无受限，与 CG01–CG13 互斥。",
      },
      {
        title: "联调样例",
        badge: "Dev API",
        text: "后端提供 /api/dev/active-management-permission-sample?permissions=... 接口用于联调权限维护和 PAM.004 通知。",
      },
    ],
    note: FLOW_NOTE,
  };
}

export const BUSINESS_FLOW_CATALOG = [
  ccm001Flow(),
  ccm002Flow(),
  ccm004Flow(),
  ccm005Flow(),
  ccm007Flow(),
  ccm008Flow(),
  ccm009Flow(),
  ccm010Flow(),
  ccm013DownFlow(),
  ccm013UpFlow(),
  ccm014Flow(),
  pkm001Flow(),
  pkm003Flow(),
  pkm004Flow(),
  mem001Flow(),
  mem002Flow(),
  mem003Flow(),
  mem004Flow(),
  mem005Flow(),
  mem006Flow(),
  mem007Flow(),
  pam001Flow(),
  pam002Flow(),
  pam003Flow(),
  nes001Flow(),
  nes002Flow(),
  nes003Flow(),
  nes004Flow(),
  plannedFlow(
    "NES.005",
    "NES.005.001",
    "增信及状态维护",
    "进阶",
    "保证增信、保贴增信和保兑增信等增信业务及票据状态维护。",
  ),
  nes006Flow(),
  nes007Flow(),
  plannedFlow(
    "NES.008",
    "NES.008.001",
    "回购式贴现赎回",
    "进阶",
    "回购式贴现到期赎回、逾期处理及票据权属恢复。",
  ),
  nes009Flow(),
  nes010Flow(),
  nes011Flow(),
  nes011AutoFlow(),
  plannedFlow(
    "NES.012",
    "NES.012.001",
    "追索通知",
    "进阶",
    "持票人向被追索人发起追索，票交所完成责任顺序解析和转发。",
  ),
  plannedFlow(
    "NES.013",
    "NES.013.001",
    "追索同意清偿",
    "进阶",
    "被追索人同意清偿，票交所衔接 DVP 清算和票据权属恢复。",
  ),
  nes014Flow(),
  nes015Flow(),
  plannedFlow(
    "NES.016",
    "NES.016.001",
    "主动付款",
    "进阶",
    "承兑人主动发起付款，票交所衔接 DVP 清算、票据结清和跨渠道通知。",
  ),
];

export function getBusinessFlow(flowId) {
  return (
    BUSINESS_FLOW_CATALOG.find(
      (flow) => flow.id === flowId && flow.status === "available",
    ) ?? BUSINESS_FLOW_CATALOG.find((flow) => flow.status === "available")
  );
}
