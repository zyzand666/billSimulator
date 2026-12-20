export const STATUS_LABELS = {
  RECEIVED: "已接收",
  APPLICATION_ACCEPTED: "申请已受理",
  COMPLETED: "已完成",
  REJECTED: "已拒绝",
  CANCELED: "已撤销",
  FAILED: "处理失败",
  GENERATED: "已生成",
  SETTLED: "已清偿",
  PARTIALLY_SETTLED: "部分清偿",
  CLEARING_FAILED: "DVP 清算失败",
};

export const SEND_LABELS = {
  PENDING: "待发送",
  STAGED: "压测蓄水",
  CLAIMED: "发送中",
  SENDING: "发送中",
  SENT: "已发送",
  SUCCESS: "发送成功",
  RETRY_WAIT: "等待重试",
  FAILED: "发送失败",
  CANCELED: "已取消",
  NOT_REQUIRED: "内部处理",
};

export const DOWNLINK_PLAN_STATUS_LABELS = {
  ACTIVE: "进行中",
  COMPLETED: "已完成",
  PARTIAL_FAILED: "部分失败",
  CANCELED: "已取消",
};

export const DOWNLINK_TASK_TYPE_LABELS = {
  CONFIRMATION: "业务确认",
  FORWARD: "业务转发",
  DETAIL: "票据详情",
  NOTICE: "状态通知",
  MESSAGE: "普通下行",
};

export const DISCOUNT_CATEGORY_LABELS = {
  BC08: "买断式贴现",
  BC09: "回购式贴现",
  BC10: "回购式贴现赎回",
};

export const DISCOUNT_STATUS_LABELS = {
  ACTIVE: "存续",
  REDEEMED: "已赎回",
  OVERDUE: "已逾期",
  REJECTED: "已拒绝",
  CANCELED: "已撤销",
};

export const CANCEL_TYPE_LABELS = {
  BILL_WITHDRAW: "撤票申请",
  TRANSFERABILITY_REVOKE: "不得转让撤销",
  CIM002: "通用业务撤销",
};

export const CANCEL_STATUS_LABELS = {
  APPLIED: "待应答",
  SUCCEEDED: "成功",
  REJECTED: "拒绝",
  CONFLICT: "并发冲突",
};

export const DAY_END_RUN_MODE_LABELS = {
  AUTO: "自动",
  MANUAL: "人工",
  RETRY: "重跑",
};

export const DAY_END_BUSINESS_TYPE_LABELS = {
  BILL: "票据",
  PROMPT_PAYMENT: "提示付款",
  CLEARING: "清算",
  FILE_SET: "日终文件集",
  DISCOUNT: "贴现",
  REPO_DISCOUNT: "回购式贴现",
  REPO_DEAL: "回购交易",
  TRADE_QUOTE: "交易对话报价",
  TRADE_CLICK: "点击成交报价",
  TRADE_ANONYMOUS: "匿名点击报价",
  TRADE_INQUIRY: "意向询价",
  REDISCOUNT_APPLY: "再贴现申请",
  APPROVAL: "人工待办",
  RECONCILIATION: "对账",
  BUSINESS_DATE: "票交所业务日期",
};

export const DAY_END_RESULT_CODE_LABELS = {
  BILL_MARKED_DUE: "已推进到期",
  BILL_MARKED_DUE_AND_OVERDUE: "已到期并标记逾期",
  BILL_NOT_DUE: "票据尚未到期",
  BILL_DUE_DATE_MISSING: "缺少到期日",
  BILL_NOT_DUE_TOMORROW: "非次日到期无需清退",
  BILL_DUE_STATE_UNCHANGED: "状态不允许到期推进",
  BILL_MARKED_OVERDUE: "已标记逾期",
  BILL_ALREADY_OVERDUE: "票据已逾期",
  BILL_MATURITY_STATE_UNCHANGED: "状态不允许到期/逾期推进",
  BILL_OVERDUE_STATE_UNCHANGED: "状态不允许逾期推进",
  PROMPT_PAYMENT_AUTO_REJECTED: "提示付款已自动拒付",
  PROMPT_PAYMENT_AUTO_REJECT_SKIPPED: "无需自动拒付",
  PENDING_BUSINESS_EXPIRED: "未应答业务已清退",
  PENDING_BUSINESS_EXPIRY_SKIPPED: "无需清退",
  REPO_DEAL_MATURED: "回购到期已结清/解押",
  REPO_DEAL_NOT_DUE: "回购尚未到期",
  REPO_DEAL_ALREADY_PROCESSED: "回购到期已处理",
  REPO_DISCOUNT_OVERDUE_RELEASED: "回购贴现逾期已释放",
  REPO_DISCOUNT_NOT_OVERDUE: "回购贴现尚未逾期",
  TRADE_QUOTE_EXPIRED: "交易报价已超时终止",
  TRADE_QUOTE_EXPIRY_SKIPPED: "交易报价无需清退",
  TRADE_CLICK_EXPIRED: "点击报价已超时终止",
  TRADE_CLICK_EXPIRY_SKIPPED: "点击报价无需清退",
  TRADE_ANON_EXPIRED: "匿名点击已超时终止",
  TRADE_ANON_EXPIRY_SKIPPED: "匿名点击无需清退",
  TRADE_INQUIRY_EXPIRED: "意向询价已超时失效",
  TRADE_INQUIRY_EXPIRY_SKIPPED: "意向询价无需清退",
  REDISCOUNT_EXPIRED: "再贴现申请已超时终止",
  REDISCOUNT_EXPIRY_SKIPPED: "再贴现申请无需清退",
  MATURITY_PROMPT_PROCESSED: "到期提示付款已处理",
  MATURITY_PROMPT_SKIPPED: "到期提示付款已跳过",
  MANUAL_CLEARING_REVIEW_REQUIRED: "需人工复核清算",
  DAY_END_FILES_READY: "日终文件已生成",
  DAY_END_FILE_GENERATION_PARTIAL: "日终文件部分失败",
  DAY_END_COMPLETION_MARKER_MISSING: "完成标记未生成",
  DAY_END_ITEM_FAILED: "处理失败",
  PAYMENT_NOT_FOUND: "付款记录不存在",
  BUSINESS_DATE_SWITCHED: "业务日期已切换",
  BUSINESS_DATE_ALREADY_SWITCHED: "业务日期已是目标日",
  DAY_END_SWITCH_KEY_INVALID: "切日业务键错误",
  DAY_END_SWITCH_DATE_MISMATCH: "切日日期不一致",
};

export const DAY_END_STATUS_LABELS = {
  CREATED: "待执行",
  RUNNING: "执行中",
  SUCCEEDED: "成功",
  PARTIAL_FAILED: "部分失败",
  FAILED: "失败",
  CANCELED: "已取消",
  PENDING: "待处理",
  PROCESSING: "处理中",
  SKIPPED: "已跳过",
  RETRY_WAIT: "等待重试",
};

export const DAY_END_JOB_LABELS = {
  BILL_DUE_TRANSITION: "到期/逾期状态推进",
  PROMPT_PAYMENT_AUTO_REJECT: "提示付款日终自动拒付",
  PENDING_BUSINESS_EXPIRY: "未应答业务日终清退",
  PROMPT_PAYMENT_BATCH: "批量提示付款",
  CLEARING_UNRESOLVED: "清算未完成检查",
  DAY_END_FILE_GENERATION: "日终文件生成",
  BUSINESS_DATE_SWITCH: "切日",
};

export const DAY_END_JOB_SEQUENCE = [
  "PENDING_BUSINESS_EXPIRY",
  "BILL_DUE_TRANSITION",
  "PROMPT_PAYMENT_AUTO_REJECT",
  "PROMPT_PAYMENT_BATCH",
  "CLEARING_UNRESOLVED",
  "DAY_END_FILE_GENERATION",
  "BUSINESS_DATE_SWITCH",
];

// 已下线任务只用于历史运行的可读展示，不进入任务下拉和时序节点。
export const DAY_END_LEGACY_JOB_LABELS = {
  BILL_OVERDUE_TRANSITION: "逾期状态推进（已合并）",
  REPO_DISCOUNT_DUE: "回购式贴现到期",
  APPROVAL_TIMEOUT: "人工任务超时处理",
  DAY_END_RECONCILIATION: "日终对账执行",
};

export const DAY_END_JOB_META = {
  BILL_DUE_TRANSITION: {
    phase: "票据状态",
    description: "到期日当日日终仍未结清的票据推进为已到期并标记逾期；到期日已过的补跑票在同一任务内一并处理。",
  },
  PROMPT_PAYMENT_AUTO_REJECT: {
    phase: "付款清算",
    description: "对申请日日终仍未应答的提示付款自动拒付，恢复票据并通知相关方。",
  },
  PENDING_BUSINESS_EXPIRY: {
    phase: "业务清退",
    description: "对到期前一日或申请当日日终仍未应答的保证、质押、质押解除、贴现和追索同意清偿恢复票据并清退业务。",
  },
  PROMPT_PAYMENT_BATCH: {
    phase: "付款清算",
    description: "生成到期票据付款待办，按配置决定是否主动发起。",
  },
  CLEARING_UNRESOLVED: {
    phase: "付款清算",
    description: "识别排队或未完成的清算记录并形成处理结果。",
  },
  DAY_END_FILE_GENERATION: {
    phase: "文件对账",
    description: "生成六类日终文件，并在全部成功后形成完成标记。",
  },
  BUSINESS_DATE_SWITCH: {
    phase: "切日",
    description:
      "校验五个收口任务成功后推进票交所业务日期，并向参与机构下发 CCM.004.002 系统状态变更通知。",
  },
};

export const FILE_TYPE_LABELS = {
  MESSAGE_RECONCILIATION: "报文对账文件",
  CLEARING_SETTLEMENT_DETAIL: "清算结算明细文件",
  SETTLED_BILL: "结清票据文件",
  PROMPT_PAYMENT_UNPAID: "提示付款拒付文件",
  BATCH_CLEARING_PREDICTION: "批量清算预测文件",
  ACCEPTED_MATURITY_HISTORY: "承兑到期票据历史行为文件",
  COMPLETION_MARKER: "日终完成标记",
};

export const FILE_STATUS_LABELS = {
  PLANNED: "待生成",
  GENERATING: "生成中",
  GENERATED: "已生成",
  VALIDATED: "已校验",
  AVAILABLE: "可下载",
  FAILED: "失败",
  CANCELED: "已取消",
};

export const RECON_STATUS_LABELS = {
  RUNNING: "对账中",
  BALANCED: "已平账",
  MISMATCHED: "存在差异",
  FAILED: "对账失败",
  OPEN: "待处理",
  ACKNOWLEDGED: "已确认",
  CORRECTED: "已修正",
  IGNORED: "已忽略",
};

export const TRANSFER_TYPE_LABELS = {
  DOWNLOAD: "下载",
  PUSH: "推送",
  RETRY: "重传",
  RECEIVE: "接收",
};

export const TRANSFER_STATUS_LABELS = {
  SUCCEEDED: "成功",
  FAILED: "失败",
  REJECTED: "拒绝",
};

export const REPROCESS_LABELS = {
  OPEN: "待补收",
  REPROCESSED: "已补收",
  ALREADY_PROCESSED: "已处理",
  STILL_FAILED: "仍失败",
  FAILED: "处理异常",
};

export const SYSTEM_STATUS_LABELS = {
  SS00: "营业阶段",
  SS01: "日终阶段",
};

export const SYSTEM_STATUS_OPTIONS = [
  { value: "SS00", label: "SS00 营业阶段" },
  { value: "SS01", label: "SS01 日终阶段" },
];

export const PROTOCOL_FAILURE_STAGE_LABELS = {
  HEADER: "报文头校验",
  XSD: "XSD 结构校验",
  XML: "XML 解析",
  PROTOCOL: "协议校验",
  SYSTEM: "系统处理",
};

export const PROTOCOL_FAILURE_ERROR_LABELS = {
  BODY_CHECKSUM_MISMATCH: "报文体摘要不匹配",
  BODY_LENGTH_MISMATCH: "报文体长度不匹配",
  BUSINESS_SUBJECT_XML_INVALID: "业务主体报文格式错误",
  DUPLICATE_MESSAGE_ID: "报文标识重复",
  HANDLER_NOT_FOUND: "未找到报文处理器",
  HEADER_BEGIN_INVALID: "报文头起始标识错误",
  HEADER_END_INVALID: "报文头结束标识错误",
  HEADER_FIELD_INVALID: "报文头字段格式错误",
  HEADER_FIELD_TOO_LONG: "报文头字段超长",
  HEADER_LENGTH_INVALID: "报文头长度错误",
  HEADER_TOO_SHORT: "报文头长度不足",
  INTERNAL_PROCESSING_ERROR: "系统内部处理错误",
  MESSAGE_DIRECTION_INVALID: "报文方向非法",
  MESSAGE_ID_CONFLICT: "报文标识冲突",
  MESSAGE_ID_MISSING: "缺少报文标识",
  RAW_PAYLOAD_MISSING: "原始传输报文为空",
  REPROCESS_INTERNAL_ERROR: "补收处理异常",
  SHA256_FAILED: "报文摘要计算失败",
  XML_BOM_INVALID: "报文包含非法 BOM",
  XML_EMPTY: "报文体为空",
  XML_ENCODING_INVALID: "报文体编码错误",
  XML_MAIN_BODY_MISSING: "缺少报文体 MainBody",
  XML_PARSE_FAILED: "XML 解析失败",
  XML_ROOT_INVALID: "XML 根节点错误",
  XML_SERIALIZE_FAILED: "XML 序列化失败",
  XSD_DIRECTION_INVALID: "报文方向错误",
  XSD_LOAD_FAILED: "XSD 加载失败",
  XSD_NOT_FOUND: "未找到 XSD",
  XSD_VALIDATION_ERROR: "XSD 校验执行失败",
  XSD_VALIDATION_FAILED: "XSD 校验未通过",
};

export const BILL_TYPE_LABELS = {
  AC01: "银票/财票",
  AC02: "商票",
};

export const BILL_STATUS_LABELS = {
  "已出票": "已出票",
  "已承兑": "已承兑",
  "已收票": "已收票",
  "已到期": "已到期",
  "已终止": "已终止",
  "已结清": "已结清",
};

export const BILL_CIRCULATION_LABELS = {
  "待收票": "待收票",
  "处理中": "处理中",
  "可流通": "可流通",
  "不可转让": "不可转让",
  "已质押": "已质押",
  "待赎回": "待赎回",
  "托收在途": "托收在途",
  "追索中": "追索中",
  "已结束": "已结束",
};

export const BILL_RISK_LABELS = {
  RS00: "非风险票据",
  RS01: "挂失止付",
  RS02: "公示催告",
  RS03: "司法冻结",
  RS05: "争议票据",
  RS06: "除权判决",
};

export const ENABLE_DISCOUNT_LEDGER = false;
export const ENABLE_COMMAND_CENTER = false;
export const ENABLE_DEMO_THEATER = false;

export const PAGE_GROUPS = {
  monitoring: "联调监控",
  bills: "票据业务",
  access: "主体与接入",
  trading: "票据交易",
  testTools: "测试工具",
  system: "日终与系统",
};

export const PAGE_DEFINITIONS = [
  {
    id: "messages",
    group: "monitoring",
    label: "报文查询",
    title: "报文查询",
    description: "按编号、票据、状态检索报文并查看原始 XML 与完整对话链",
  },
  {
    id: "exceptions",
    group: "monitoring",
    label: "异常处理",
    title: "报文异常查询与处理",
    description: "定位协议异常、查看原始报文并重新补收处理",
  },
  {
    id: "downlinks",
    group: "monitoring",
    label: "异步下行",
    title: "异步下行任务",
    description: "查看下行计划与发送尝试，点击任务在右侧改期、取消或重发",
  },
  ...(ENABLE_COMMAND_CENTER
    ? [
        {
          id: "command-center",
          group: "monitoring",
          label: "指挥大屏",
          title: "CPES 全景指挥大屏",
          description:
            "实时报文粒子拓扑、CPES V1.4 协议全景周期表、单票血缘拆分星图与一键自动驾驶演练（支持 F11 全屏）",
        },
      ]
    : []),
  {
    id: "bills",
    group: "bills",
    label: "票据查询",
    title: "票据查询",
    description: "分页查看流经模拟器的全部票据主档、权属、金额和业务状态",
  },
  {
    id: "business-initiation",
    group: "bills",
    label: "票据业务发起",
    title: "票据业务发起",
    description: "选择账户和票据，主动发起出票、承兑、收票、背书、贴现、质押等业务",
  },
  {
    id: "response-policies",
    group: "bills",
    label: "默认应答策略",
    title: "默认应答策略",
    description: "按业务报文控制虚拟机构默认同意或拒绝，并处理待人工应答任务",
  },
  {
    id: "trade-info",
    group: "bills",
    label: "贸易信息",
    title: "贸易信息登记",
    description: "查询 CIM.031 贸易背景登记的合同、发票、其他凭证、附件和查询应答",
  },
  {
    id: "cancellations",
    group: "bills",
    label: "撤销业务",
    title: "撤销类业务",
    description: "查询撤票和不得转让标记撤销结果及完整对话链",
  },
  {
    id: "subjects",
    group: "access",
    label: "业务主体",
    title: "业务主体与账户",
    description: "查看企业、账户、交易员和主数据变更历史",
  },
  {
    id: "public-control",
    group: "access",
    label: "公共控制",
    title: "公共控制 / CCM",
    description: "发起营业日调整、基础数据变更、强制退出、证书绑定和故障通知，并查看证书与发送记录",
  },
  {
    id: "security",
    group: "access",
    label: "安全控制",
    title: "安全控制 / PKM",
    description: "查看系统 SM2 公私钥、渠道公钥登记和最近 PKM 报文",
  },
  {
    id: "trade-transfer",
    group: "trading",
    label: "转贴现",
    title: "转贴现与回购交易",
    description:
      "发起并查询转贴现、质押式/买断式回购报价、询价与点击成交",
  },
  {
    id: "rediscount",
    group: "trading",
    label: "再贴现",
    title: "再贴现业务与人行审批",
    description:
      "发起再贴现质押/买断申请，模拟人行审批退回、作废及授信关系通知",
  },
  {
    id: "scenario-factory",
    group: "testTools",
    label: "场景造票与时空机",
    title: "场景造票工厂与单票时空机",
    description:
      "3 秒合成复杂拆包/背书/贴现/质押/追索真票（支持外部未实现功能代签解耦），并提供不动全局营业日的单票时间折叠",
  },
  {
    id: "load-test",
    group: "testTools",
    label: "压测造票与洪峰",
    title: "批量压测造票与下行洪峰发射器",
    description:
      "面向 500～2000+ 张票据与 50～200 TPS 下行压测：支持真实业务批量造票与高并发纯下行洪峰、蓄水一键开闸、实时调速与延迟监控",
  },
  {
    id: "chaos-studio",
    group: "testTools",
    label: "混沌故障注入台",
    title: "CPES 混沌工程故障注入台",
    description:
      "对入站与下行链路精准注入延迟、乱序、幂等轰炸、瞬断抖动、假超时、强制拒收与渠道突袭（强制作用域 + TTL 熔断）",
  },
  {
    id: "ai-hub",
    group: "testTools",
    label: "AI 接入中心",
    title: "双模 AI 接入中心（MCP / Skill）",
    description:
      "原生 Java 8 MCP Server（Streamable HTTP / SSE）、OpenAPI 3.0、动态 SKILL.md 与零依赖 CLI 套件及高内聚聚合 / 全量 AI 工具试跑审计台",
  },
  {
    id: "day-end",
    group: "system",
    label: "日终批处理",
    title: "日终批处理",
    description: "按业务日期查看任务执行态势，点击任务节点查看逐笔检查点，失败明细可单独重跑",
  },
  {
    id: "reconciliation",
    group: "system",
    label: "对账与文件",
    title: "对账与批量文件",
    description: "按业务日期查看当日文件集，生成和下载日终文件，导入外部文件并处理对账差异",
  },
  {
    id: "parameter-config",
    group: "system",
    label: "参数配置",
    title: "参数配置",
    description: "管理测试环境入站报文解析和校验运行参数",
  },
  {
    id: "business-flows",
    group: "system",
    label: "业务流程展示",
    title: "业务流程展示",
    description: "以时序图查看常用报文流转、模拟器处理和票据状态变化",
  },
];

export const MESSAGE_PAGE_SIZE_OPTIONS = [20, 50, 100, 500];

export const HISTORY_PAGE_SIZE_OPTIONS = [5, 10, 20, 50];

export const DIRECTION_LABELS = {
  A_TO_EX: "机构A → 票交所",
  EX_TO_A: "票交所 → 机构A",
  EX_TO_B: "票交所 → 机构B",
  EX_TO_EXT: "票交所 → 外部报备机构",
  EX_TO_ALL: "票交所 → 全市场广播",
  B_TO_EX: "机构B → 票交所",
  U: "上行 · 机构 → 票交所",
  D: "下行 · 票交所 → 机构",
};

export const MESSAGE_ORIGIN_LABELS = {
  EXCHANGE: "票交所侧",
  INTERNAL: "内部渠道",
  EXTERNAL: "外部机构",
  EXTERNAL_A: "机构A",
  VIRTUAL_B: "虚拟机构B",
};

export const MESSAGE_ORIGIN_DESCRIPTIONS = {
  EXCHANGE: "由票交所仿真侧接收或生成的报文",
  INTERNAL: "由内部模拟渠道 100596、100597、100598 等发送的报文",
  EXTERNAL: "由外部机构或动态报备渠道发送的报文",
  EXTERNAL_A: "由机构 A 渠道发送的报文",
  VIRTUAL_B: "由虚拟机构 B 作为交易对手自动应答生成的报文",
};

export const MESSAGE_RESULT_LABELS = {
  SUCCESS: "成功",
  FAILURE: "失败",
};

export const APPROVAL_ACTION_LABELS = {
  MANUAL: "人工签收",
  AUTO_ACCEPT: "自动同意",
  AUTO_REJECT: "自动拒绝",
  CLEARING_QUEUE: "清算排队",
  CLEARING_FAIL: "清算失败",
  NO_RESPONSE: "无响应",
};

/*
 * 默认应答策略卡片的操作提示：按开关当前指向给出实际自动应答结果。
 * 提示收票、承兑、保证、质押、质押解除、背书、贴现、回购式贴现赎回、提示付款和
 * 追索同意清偿统一由 Cim004ResponseService 生成 CIM.004.002；交易类业务分别由
 * TradeCounterpartyService、TradeClickResponseService、TradeAnonymousClickService
 * 生成 CES.011.002、CES.030.002 和 CES.034.002，点击成交拒绝和匿名点击不撮合
 * 只关闭待办、不生成应答报文。
 */
export const DEFAULT_RESPONSE_REPLY_HINTS = {
  COLLECTION: {
    accept: "自动回复签收 CIM.004.002",
    reject: "自动回复拒签 CIM.004.002",
  },
  ACCEPTANCE: {
    accept: "自动回复承兑 CIM.004.002",
    reject: "自动回复拒绝承兑 CIM.004.002",
  },
  GUARANTEE: {
    accept: "自动回复同意保证 CIM.004.002",
    reject: "自动回复拒绝保证 CIM.004.002",
  },
  PLEDGE: {
    accept: "自动回复同意质押 CIM.004.002",
    reject: "自动回复拒绝质押 CIM.004.002",
  },
  PLEDGE_RELEASE: {
    accept: "自动回复同意解押 CIM.004.002",
    reject: "自动回复拒绝解押 CIM.004.002",
  },
  ENDORSEMENT: {
    accept: "自动回复同意背书 CIM.004.002",
    reject: "自动回复拒绝背书 CIM.004.002",
  },
  DISCOUNT: {
    accept: "自动回复同意贴现 CIM.004.002",
    reject: "自动回复拒绝贴现 CIM.004.002",
  },
  DISCOUNT_REDEMPTION: {
    accept: "自动回复同意赎回 CIM.004.002",
    reject: "自动回复拒绝赎回 CIM.004.002",
  },
  TRADE_QUOTE: {
    accept: "自动回复接受报价 CES.011.002",
    reject: "自动回复拒绝报价 CES.011.002",
  },
  TRADE_REPO_PLEDGE: {
    accept: "自动回复接受质押回购 CES.011.002 并下发 CES.006.002",
    reject: "自动回复终止质押回购 CES.011.002 并下发 CES.012.002",
  },
  TRADE_REPO_BUYOUT: {
    accept: "自动回复接受买断回购 CES.011.002 并下发 CES.009.002",
    reject: "自动回复终止买断回购 CES.011.002 并下发 CES.012.002",
  },
  TRADE_CLICK: {
    accept: "自动回复接受成交 CES.030.002",
    reject: "自动拒绝，不生成应答报文",
  },
  TRADE_ANONYMOUS: {
    accept: "自动撮合并发送 CES.034.002 成交通知",
    reject: "自动拒绝，不撮合、不生成应答报文",
  },
  REDISCOUNT_PLEDGE: {
    accept: "模拟人行审批通过并下发 CES.021.002 成交通知",
    reject: "模拟人行退回机构并下发 CES.024.002 审批结果通知",
  },
  REDISCOUNT_BUYOUT: {
    accept: "模拟人行审批通过并下发 CES.023.002 成交通知",
    reject: "模拟人行退回机构并下发 CES.024.002 审批结果通知",
  },
  PROMPT_PAYMENT: {
    accept: "自动回复同意付款 CIM.004.002",
    reject: "自动回复拒付 CIM.004.002",
  },
  RECOURSE_SETTLEMENT: {
    accept: "自动回复同意清偿 CIM.004.002",
    reject: "自动回复拒绝清偿 CIM.004.002",
  },
};

export const DEFAULT_RESPONSE_REPLY_HINT_FALLBACK = {
  accept: "自动回复同意 CIM.004.002",
  reject: "自动回复拒绝 CIM.004.002",
};

export const MESSAGE_LABELS = {
  "NES.001.001": "出票信息登记",
  "NES.002.001": "提示承兑",
  "NES.003.001": "提示收票",
  "NES.004.001": "保证申请",
  "NES.005.001": "增信及状态维护",
  "NES.006.001": "背书转让",
  "NES.007.001": "贴现申请",
  "NES.008.001": "回购式贴现赎回",
  "NES.009.001": "质押申请",
  "NES.010.001": "质押解除",
  "NES.011.001": "提示付款",
  "NES.012.001": "追索通知",
  "NES.013.001": "追索同意清偿",
  "NES.014.001": "撤票申请",
  "NES.015.001": "不得转让撤销",
  "NES.016.001": "主动付款",
  "CES.001.002": "转贴现对话报价",
  "CES.002.002": "转贴现报价转发",
  "CES.003.002": "转贴现成交通知",
  "CES.004.002": "质押式回购对话报价",
  "CES.005.002": "质押式回购报价转发",
  "CES.006.002": "质押式回购成交通知",
  "CES.007.002": "买断式回购对话报价",
  "CES.008.002": "买断式回购报价转发",
  "CES.009.002": "买断式回购成交通知",
  "CES.010.002": "交易业务确认",
  "CES.011.002": "对话报价应答",
  "CES.012.002": "对话报价终止",
  "CES.013.002": "转贴现意向询价",
  "CES.014.002": "转贴现意向询价转发",
  "CES.015.002": "质押式回购意向询价",
  "CES.016.002": "质押式回购询价转发",
  "CES.017.002": "买断式回购意向询价",
  "CES.018.002": "买断式回购询价转发",
  "CES.019.002": "意向询价撤销",
  "CES.020.002": "再贴现质押式回购申请",
  "CES.021.002": "再贴现质押式回购成交",
  "CES.022.002": "再贴现买断申请",
  "CES.023.002": "再贴现买断成交",
  "CES.024.002": "再贴现审批结果通知",
  "CES.025.002": "再贴现作废申请",
  "CES.026.002": "再贴现授信通知",
  "CES.027.002": "再贴现受理关系通知",
  "CES.028.002": "转贴现点击成交报价",
  "CES.029.002": "转贴现点击成交转发",
  "CES.030.002": "转贴现点击成交应答",
  "CES.031.002": "点击成交报价撤销",
  "CES.032.002": "点击成交状态更新",
  "CES.033.002": "质押式回购匿名点击",
  "CES.034.002": "匿名点击匹配成功",
  "CES.035.002": "匿名点击票据提交",
  "CES.036.002": "匿名点击报价撤销",
  "CES.037.002": "匿名点击状态更新",
  "MEM.001.002": "业务办理渠道通知",
  "MEM.002.002": "机构参与者通知",
  "MEM.003.002": "交易员通知",
  "MEM.004.002": "机构新原关系通知",
  "MEM.005.002": "机构参与者创建修改通知",
  "MEM.006.001": "机构参与者维护",
  "MEM.007.001": "企业参与者维护",
  "MEM.008.001": "企业参与者查询",
  "MEM.009.001": "企业参与者查询应答",
  "MEM.011.001": "支付信用查询",
  "MEM.012.001": "支付信用查询应答",
  "MEM.013.001": "企业补充信息登记",
  "PAM.001.001": "主动管理申请",
  "PAM.002.001": "主动管理维护",
  "PAM.003.001": "主动管理权限维护",
  "PAM.004.001": "主动管理通知",
  "CAS.001.002": "通用结算结果",
  "CAS.002.002": "资金清算排队",
  "CAS.016.001": "资金清算结果",
  "CIM.001.002": "通用业务确认",
  "CIM.002.002": "通用业务撤销",
  "CIM.003.002": "通用业务转发",
  "CIM.004.002": "通用业务应答",
  "PKM.001.001": "加密公钥申请",
  "PKM.002.001": "加密公钥申请应答",
  "PKM.003.001": "渠道加密公钥登记",
  "PKM.004.001": "系统密钥更新广播",
  "CCM.001.002": "营业日调整通知",
  "CCM.002.002": "基础数据变更通知",
  "CCM.004.002": "系统状态变更通知",
  "CCM.005.002": "登录/退出申请",
  "CCM.006.002": "登录/退出应答",
  "CCM.007.002": "强制退出登录通知",
  "CCM.008.002": "自由格式信息",
  "CCM.013.002": "数字证书绑定通知",
  "CCM.014.002": "故障通知",
  "CCM.009.002": "业务查询",
  "CCM.010.002": "业务查复",
  "CIM.018.001": "通用业务通知",
  "CIM.019.001": "通用票据信息变更通知",
  "CIM.023.001": "冻结/解除冻结",
  "CIM.024.001": "票据信息查询申请",
  "CIM.025.001": "票据详细信息下发",
  "CIM.031.001": "贸易信息登记申请",
  "CIM.032.001": "贸易信息查询申请",
  "CIM.033.001": "贸易信息查询应答",
};

export const TRADE_INFO_BEHAVIOR_LABELS = {
  BB01: "出票",
  BB02: "背书",
};

export const TRADE_INFO_REGISTRATION_TYPE_LABELS = {
  OT01: "新增",
  OT02: "修改",
  OT03: "删除",
  OT04: "补充",
};

export const TRADE_INFO_MODE_LABELS = {
  TM01: "货物贸易",
  TM02: "服务贸易",
  TM03: "货服贸易",
  TM04: "其他",
};

export const TRADE_INFO_STATUS_LABELS = {
  ACTIVE: "有效",
  DELETED: "已删除",
};

export const TRADE_CONTRACT_TYPE_LABELS = {
  TIT01: "合同",
  TIT02: "订单",
};

export const TRADE_INVOICE_TYPE_LABELS = {
  IT01: "增值税专用发票",
  IT02: "增值税普通发票",
  IT03: "全电发票",
};

export const TRADE_DOCUMENT_TYPE_LABELS = {
  CONTRACT: "合同/订单",
  INVOICE: "发票",
  OTHER: "其他凭证",
};
