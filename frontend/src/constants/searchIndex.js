import { BUSINESS_FLOW_CATALOG, flowCategoryKey } from "./businessFlows";
import { NOTIFICATION_SCENARIOS } from "./notificationScenarios";
import { PAGE_DEFINITIONS, PAGE_GROUPS } from "./labels";

/**
 * 全局搜索索引。
 *
 * 只索引前端已知的页面、页内功能动作、业务流程和结构化编号，不访问业务接口：
 * - 页面：来自 PAGE_DEFINITIONS，加常见叫法别名；
 * - 功能：人工维护的页内动作，`guide.target` 指向跳转后要滚动并高亮的控件；
 * - 流程：输入报文编号时按需从 BUSINESS_FLOW_CATALOG 生成；
 * - 数据入口：30 位票据包号、30 位消息 ID、6 位渠道号生成带筛选参数的跳转。
 */

const PAGE_BY_ID = new Map(PAGE_DEFINITIONS.map((page) => [page.id, page]));

const pagePath = (pageId) => {
  const page = PAGE_BY_ID.get(pageId);
  return page ? `${PAGE_GROUPS[page.group] ?? "页面"} / ${page.label}` : "";
};

const PAGE_ALIASES = {
  messages: ["报文", "报文查询", "消息", "xml", "对话链", "报文详情", "查询报文"],
  bills: ["票据", "票据查询", "票据台账", "票面", "权属", "票据包号"],
  exceptions: ["异常", "协议异常", "补收", "重处理", "失败报文", "异常处理"],
  downlinks: ["下行", "异步下行", "发送任务", "重发", "改期", "取消发送", "outbox"],
  "command-center": [
    "指挥大屏",
    "大屏",
    "指挥中心",
    "拓扑",
    "粒子",
    "自动驾驶",
    "演练",
    "汇报",
    "演示",
    "协议矩阵",
    "周期表",
    "血缘",
    "星图",
    "f11",
    "全景",
  ],
  cancellations: ["撤销", "撤票", "不得转让", "撤销业务"],
  "trade-transfer": [
    "转贴现",
    "票据交易",
    "回购",
    "质押式回购",
    "买断式回购",
    "对话报价",
    "意向询价",
    "点击成交",
    "匿名点击",
    "ces001",
    "ces004",
    "ces007",
    "ces013",
    "ces015",
    "ces017",
    "ces028",
    "ces033",
  ],
  rediscount: [
    "再贴现",
    "人行",
    "票据交易",
    "再贴现质押",
    "再贴现买断",
    "再贴现授信",
    "受理关系",
    "ces020",
    "ces022",
    "ces024",
    "ces025",
    "ces026",
    "ces027",
  ],
  "scenario-factory": [
    "测试工具",
    "场景造票",
    "场景工厂",
    "造票",
    "造数",
    "时空机",
    "单票调期",
    "单票时空机",
    "代签",
    "模拟代签",
    "scenario",
    "timewarp",
  ],
  "load-test": [
    "测试工具",
    "压测",
    "压测造票",
    "批量造票",
    "下行洪峰",
    "洪峰",
    "蓄水",
    "开闸",
    "tps",
    "并发",
    "吞吐",
    "靶机",
    "loadtest",
    "burst",
  ],
  "chaos-studio": [
    "测试工具",
    "混沌",
    "混沌工程",
    "故障注入",
    "混沌故障注入台",
    "延迟",
    "乱序",
    "幂等轰炸",
    "重复投递",
    "瞬断",
    "抖动",
    "假超时",
    "强制拒收",
    "渠道突袭",
    "紧急熔断",
    "chaos",
  ],
  "ai-hub": [
    "测试工具",
    "ai",
    "ai接入",
    "ai接入中心",
    "mcp",
    "mcp server",
    "openapi",
    "skill",
    "skill.md",
    "cli",
    "deepseek",
    "智能体",
    "审计流",
    "演练剧本",
    "诊断包",
  ],
  "trade-info": [
    "贸易",
    "贸易信息",
    "贸易背景",
    "贸易合同",
    "发票",
    "合同",
    "其他凭证",
    "cim031",
    "cim032",
    "cim033",
  ],
  "business-initiation": [
    "发起",
    "出票",
    "承兑",
    "提示收票",
    "背书",
    "贴现",
    "质押",
    "解质押",
    "撤票申请",
    "业务发起",
  ],
  subjects: [
    "企业",
    "账户",
    "业务主体",
    "渠道",
    "交易员",
    "主数据",
    "报备",
    "承接关系",
    "pam",
    "主动管理",
    "主动管理账户",
    "主办账户",
  ],
  "response-policies": [
    "应答",
    "默认应答",
    "自动应答",
    "人工应答",
    "待办",
    "审批",
    "策略",
    "同意",
    "拒绝",
    "仿真控制",
  ],
  "public-control": [
    "ccm",
    "公共控制",
    "营业日调整",
    "基础数据",
    "强制退出",
    "故障通知",
    "数字证书",
    "广播",
  ],
  security: ["pkm", "pkm004", "安全", "sm2", "公钥", "私钥", "密钥", "密钥更新", "签名"],
  "day-end": ["日终", "批处理", "跑批", "切日", "任务", "检查点", "重跑", "日终任务"],
  reconciliation: ["对账", "文件", "日终文件", "生成文件", "上传文件", "差异", "完成标记"],
  "parameter-config": ["参数", "配置", "设置", "字号", "刷新间隔", "自动任务", "贸易背景"],
  "business-flows": [
    "流程",
    "时序",
    "报文流程",
    "业务流程图",
    "教学",
    "流程展示",
    "pam",
    "主动管理",
  ],
};

const PAGE_GUIDE_TARGETS = {
  messages: {
    target: '[data-guide="message-filters"]',
    hint: "已进入报文查询，可在这里按票据包号、报文号或消息 ID 筛选",
  },
  bills: {
    target: '[data-guide="bill-filters"]',
    hint: "已进入票据查询，可在这里按票据包号、状态或权属筛选",
  },
  exceptions: {
    target: ".failure-panel",
    hint: "已进入异常处理，点击异常行查看原始报文并补收",
  },
  downlinks: {
    target: ".downlink-panel",
    hint: "已进入异步下行，点击任务行可改期、取消或重发",
  },
  "command-center": {
    target: '[data-guide="command-center-autopilot"]',
    hint: "已进入指挥大屏，可点击「一键自动驾驶」自动演练全流程或点右侧「F11 全屏大屏」汇报展示",
  },
  cancellations: {
    target: ".cancellation-panel",
    hint: "已进入撤销业务，点击记录查看详情和完整对话链",
  },
  "trade-transfer": {
    target: '[data-guide="trade-transfer-actions"]',
    hint: "已进入转贴现与回购交易，可选择卡片发起交易或在下方台账人工应答、撤销",
  },
  rediscount: {
    target: '[data-guide="rediscount-arena"]',
    hint: "已进入再贴现双屏审批台，左侧商行选票查授信水位，右侧人行审批放款或下发授信/受理关系",
  },
  "trade-info": {
    target: ".trade-info-panel",
    hint: "已进入贸易信息，点击登记记录查看合同、发票、凭证和报文",
  },
  "business-initiation": {
    target: '[data-guide="initiation-grid"]',
    hint: "已进入业务发起，先选一张业务卡，再选账户和票据",
  },
  subjects: {
    target: '[data-guide="subject-tab-master"]',
    hint: "已进入业务主体，企业、账户、渠道和变更历史在这里切换",
  },
  "response-policies": {
    target: '[data-guide="dvp-clearing-policy"]',
    hint: "已进入应答策略，可配置自动/人工应答、DVP 资金清算模拟与处理人工待办",
  },
  "public-control": {
    target: '[data-guide="ccm-action-bar"]',
    hint: "已进入公共控制，八个 CCM 业务动作都在这里",
  },
  security: {
    target: ".security-workspace",
    hint: "已进入安全控制，这里展示系统 SM2 密钥和渠道公钥",
  },
  "day-end": {
    target: '[data-guide="day-end-execute"]',
    hint: "已进入日终批处理，点右上角「执行日终」开始跑批",
  },
  reconciliation: {
    target: '[data-guide="files-dates"]',
    hint: "已进入对账与文件，按业务日期查看当日文件集",
  },
  "parameter-config": {
    target: '[data-guide="require-login"]',
    hint: "已进入参数配置，登录门禁和自动任务开关在这里",
  },
  "business-flows": {
    target: ".flow-tabs",
    hint: "已进入业务流程展示，按分类选择要查看的流程",
  },
};

const PAGE_ENTRIES = PAGE_DEFINITIONS.map((page) => ({
  id: `page:${page.id}`,
  kind: "page",
  label: page.label,
  description: page.description,
  pageId: page.id,
  hash: page.id,
  path: `${PAGE_GROUPS[page.group] ?? "页面"} / ${page.label}`,
  keywords: [page.label, page.title, ...(PAGE_ALIASES[page.id] ?? [])],
  guide: PAGE_GUIDE_TARGETS[page.id] ?? null,
}));

const action = (
  id,
  label,
  description,
  target,
  hint,
  { pageId = null, hash = pageId ?? "", path = null, keywords = [] } = {},
) => ({
  id: `action:${id}`,
  kind: "action",
  label,
  description,
  pageId,
  hash,
  path: path ?? (pageId ? pagePath(pageId) : "全局 / 顶栏"),
  keywords,
  guide: target ? { target, hint } : null,
});

const ACTION_ENTRIES = [
  action(
    "onboarding-quickstart",
    "联调接入速查卡",
    "查看入站地址、回调路由、当前门禁与外部联调主体速查",
    '[data-guide="onboarding-quickstart"]',
    "点左侧底部「联调接入速查」打开接入速查抽屉",
    { keywords: ["接入", "速查", "入站地址", "回调地址", "门禁", "外部主体", "onboarding"] },
  ),
  action(
    "downlink-endpoints",
    "配置下行回调地址与连通性探测",
    "热更新全局默认下行地址或按 6 位渠道分流到不同开发机，并一键探测连通性",
    '[data-guide="downlink-endpoints"]',
    "点「🧭 路由与染色配置」切换至四级优先级管道配置工作站、染色分流与回调地址",
    { pageId: "downlinks", keywords: ["回调地址", "下行地址", "渠道分流", "探测", "ping", "endpoint"] },
  ),
  action(
    "downlink-cancel-failed",
    "批量清理历史失败下行任务",
    "按当前筛选或全量把历史 FAILED 下行任务置为已取消，清空积压红标",
    '[data-guide="downlink-cancel-failed"]',
    "点「清理失败任务」一键清理历史失败下行积压",
    { pageId: "downlinks", keywords: ["清理失败", "清空下行", "批量取消", "红标"] },
  ),
  action(
    "dvp-clearing-policy",
    "DVP 资金清算失败 / 排队模拟",
    "配置提示付款、主动付款和追索清偿的 DVP 清算模拟结果（成功/排队 CAS.002/失败 CAS.001）并人工释放排队",
    '[data-guide="dvp-clearing-policy"]',
    "在这里切换 DVP 模拟模式或释放排队中的清算请求",
    { pageId: "response-policies", keywords: ["dvp", "清算失败", "资金排队", "cas001", "cas002", "释放排队"] },
  ),
  action(
    "business-date",
    "调整票交所业务日期 / 营业状态",
    "打开业务日期弹窗，预览并下发 CCM.004.002",
    ".business-date-badge",
    "点右上角的业务日期徽标打开调整弹窗",
    { keywords: ["业务日期", "营业状态", "切日", "ccm004", "调整日期"] },
  ),
  action(
    "day-end-execute",
    "执行日终",
    "按当前票交所业务日期执行七项日终任务（含切日）",
    '[data-guide="day-end-execute"]',
    "点这个按钮，选择范围并确认后执行日终任务",
    { pageId: "day-end", keywords: ["执行日终", "跑批", "日终任务", "批处理"] },
  ),
  action(
    "day-end-date",
    "切换日终业务日期",
    "只改变查看看板的业务日期，不改变执行范围",
    '[data-guide="day-end-date"]',
    "在这里切换要查看的业务日期",
    { pageId: "day-end", keywords: ["业务日期", "历史日期", "查看日期"] },
  ),
  action(
    "day-end-runs",
    "查看日终运行记录",
    "切换至运行记录页签，按任务筛选并查看历史运行",
    '[data-guide="day-end-runs"]',
    "点击「运行记录」页签查看本日或全部历史运行",
    { pageId: "day-end", keywords: ["运行记录", "重跑", "取消", "运行详情"] },
  ),
  action(
    "day-end-detail",
    "查看任务检查点并重跑失败明细",
    "展示运行摘要、失败提示和逐笔检查点",
    ".day-end-detail",
    "选中运行后，这里展示检查点；有失败时可重跑失败明细",
    { pageId: "day-end", keywords: ["检查点", "失败明细", "重跑", "票据明细"] },
  ),
  action(
    "message-filters",
    "按票据包号 / 报文号筛选报文",
    "报文查询的常用筛选条件，支持模糊匹配",
    '[data-guide="message-filters"]',
    "在这里按票据包号、报文号或消息 ID 筛选",
    { pageId: "messages", keywords: ["报文筛选", "票据包号", "消息id", "报文号"] },
  ),
  action(
    "message-detail",
    "查看报文详情与对话链",
    "点击报文行后在右侧查看原始 XML 与完整对话链",
    ".detail-panel",
    "点击左侧任一行，这里显示报文详情和对话链",
    { pageId: "messages", keywords: ["报文详情", "对话链", "xml", "原始报文"] },
  ),
  action(
    "bill-filters",
    "按票据包号筛选票据",
    "票据查询的筛选条件，支持模糊匹配和子票区间",
    '[data-guide="bill-filters"]',
    "在这里按票据包号、票面状态或权属筛选",
    { pageId: "bills", keywords: ["票据筛选", "票据状态", "票据包号", "子票区间"] },
  ),
  action(
    "bill-conversation",
    "查看票据对话链",
    "点击票据行后在右侧查看当前持票人、报文链和状态变化",
    ".bill-conversation-panel",
    "点击左侧票据行，这里显示票据详情和对话链",
    { pageId: "bills", keywords: ["票据详情", "对话链", "持票人", "票据状态"] },
  ),
  action(
    "bill-specimen",
    "查看票据正背面标准票样",
    "按票交所官方底色和布局展示所选票据的正面、附加信息与背面流转链",
    '[data-guide="bill-specimen-btn"]',
    "选中票据后点「票面正背面」按钮即可展开标准票样",
    {
      pageId: "bills",
      keywords: ["票面", "正背面", "票样", "底色", "背面", "背书联", "票据正面"],
    },
  ),
  action(
    "bill-recourse-map",
    "查看追索权连带责任地图",
    "可视化票据连带责任顺位、OP01 有限追索与回头票第 69 条约束，实战模式支持一键发起 NES.012",
    '[data-guide="bill-recourse-map-btn"]',
    "选中票据后点「⚖️ 追索责任图」查看连带责任盾牌图或发起追索",
    {
      pageId: "bills",
      keywords: ["追索", "连带责任", "责任地图", "盾牌图", "回头票", "op01", "nes012", "拒付预演"],
    },
  ),
  action(
    "rediscount-arena",
    "打开再贴现商行↔人行双屏审批台",
    "三栏实时联动展示双维度授信水位、退回重提/作废、人行待审队列及 CES.026/027 快捷调控",
    '[data-guide="rediscount-arena"]',
    "这里默认展示商行↔人行双屏审批台，可在左栏选票预览授信水位，右栏人行审批放款或调额",
    {
      pageId: "rediscount",
      keywords: ["再贴现双屏", "人行审批台", "授信水位", "再贴现授信", "受理关系", "ces020", "ces026", "ces027"],
    },
  ),
  action(
    "exception-list",
    "处理协议异常报文",
    "定位协议异常、查看原始报文并重新补收",
    ".failure-panel",
    "点击异常行查看原始报文，再按需补收处理",
    { pageId: "exceptions", keywords: ["协议异常", "补收", "重处理", "失败报文"] },
  ),
  action(
    "downlink-list",
    "查看异步下行任务",
    "查看下行计划与发送尝试，支持改期、取消和重发",
    ".downlink-panel",
    "点击任务行在右侧改期、取消或重发",
    { pageId: "downlinks", keywords: ["下行任务", "重发", "改期", "发送失败"] },
  ),
  action(
    "cancellation-list",
    "查看撤销类业务",
    "查询撤票和不得转让标记撤销结果及对话链",
    ".cancellation-panel",
    "点击任一撤销记录查看详情和完整对话链",
    { pageId: "cancellations", keywords: ["撤销", "撤票", "不得转让"] },
  ),
  action(
    "trade-info-list",
    "查询贸易信息登记",
    "按票据包号、行为、登记类型和单据编号查看合同、发票、其他凭证、账户明细和关联报文",
    '[data-guide="trade-info-filters"]',
    "按条件筛选后点击任一贸易信息记录，在右侧查看明细、参与方账户与 CIM.031/032/033 关联报文",
    {
      pageId: "trade-info",
      keywords: [
        "贸易信息",
        "贸易背景",
        "合同",
        "发票",
        "其他凭证",
        "cim031",
        "cim032",
        "cim033",
        "复用",
      ],
    },
  ),
  action(
    "initiation-three-in-one",
    "三合一发起出票",
    "一次填写出票信息，按出票、承兑、收票顺序自动发起",
    '[data-guide="initiation-THREE_IN_ONE"]',
    "点这张业务卡，按引导填写账户、票据和金额",
    { pageId: "business-initiation", keywords: ["三合一", "出票", "发起", "新票"] },
  ),
  action(
    "initiation-issue",
    "发起出票登记",
    "选择出票人、承兑人和收款人登记一张新票",
    '[data-guide="initiation-ISSUE"]',
    "点这张业务卡开始登记出票",
    { pageId: "business-initiation", keywords: ["出票", "登记", "nes001"] },
  ),
  action(
    "initiation-acceptance",
    "发起提示承兑",
    "对已出票/待收票的票据发起提示承兑",
    '[data-guide="initiation-ACCEPTANCE"]',
    "点这张业务卡，选择票据后提示承兑",
    { pageId: "business-initiation", keywords: ["提示承兑", "承兑", "nes002"] },
  ),
  action(
    "initiation-endorsement",
    "发起背书申请",
    "当前持票人把可流通票据背书给被背书人",
    '[data-guide="initiation-ENDORSEMENT"]',
    "点这张业务卡，选择票据和接收账户后背书",
    { pageId: "business-initiation", keywords: ["背书", "转让", "nes006"] },
  ),
  action(
    "initiation-discount",
    "发起贴现申请",
    "按利率计算利息和实付金额后发起买断式贴现",
    '[data-guide="initiation-DISCOUNT"]',
    "点这张业务卡，选择票据、利率和贴入人",
    { pageId: "business-initiation", keywords: ["贴现", "利率", "利息", "nes007"] },
  ),
  action(
    "initiation-pledge",
    "发起质押申请",
    "当前持票人把可流通票据质押给质权人",
    '[data-guide="initiation-PLEDGE"]',
    "点这张业务卡，选择票据和质权人",
    { pageId: "business-initiation", keywords: ["质押", "质权人", "nes009"] },
  ),
  action(
    "subject-tab-master",
    "企业信息报备",
    "查看企业主数据、账户和会话状态",
    '[data-guide="subject-tab-master"]',
    "已切到企业信息报备，可查看企业列表",
    {
      pageId: "subjects",
      hash: "subjects?tab=master",
      keywords: ["企业", "报备", "企业信息", "会话状态"],
    },
  ),
  action(
    "subject-tab-ticket",
    "票据账户",
    "按渠道、账号或企业名称分页检索全部票据账户，点击行直达企业详情",
    '[data-guide="subject-tab-ticket"]',
    "已切到票据账户页签",
    {
      pageId: "subjects",
      hash: "subjects?tab=ticket",
      keywords: ["票据账户", "电票账户", "账户号", "账户查询", "ticket"],
    },
  ),
  action(
    "subject-active-management",
    "查看企业主动管理账户（PAM）",
    "在企业详情中查看主办/普通主动管理账户、账户状态和受限权限清单",
    '[data-guide="subject-tab-master"]',
    "在企业信息报备列表中点击任一企业，右侧详情底部展示主动管理账户（PAM）与受限权限",
    {
      pageId: "subjects",
      hash: "subjects?tab=master",
      keywords: [
        "pam",
        "pam001",
        "pam002",
        "pam003",
        "pam004",
        "主动管理",
        "主动管理账户",
        "主办账户",
        "普通账户",
        "受限权限",
        "acctgrantinfs",
      ],
    },
  ),
  action(
    "subject-tab-settlement",
    "结算账户",
    "查看企业结算账户与开户行信息",
    '[data-guide="subject-tab-settlement"]',
    "已切到结算账户页签",
    {
      pageId: "subjects",
      hash: "subjects?tab=settlement",
      keywords: ["结算账户", "账户", "开户行"],
    },
  ),
  action(
    "subject-tab-channel",
    "渠道与承接关系 / 渠道登录退出",
    "查看渠道状态、原承接机构关系，并发送 CCM.005 登录/退出",
    '[data-guide="subject-tab-channel"]',
    "已切到渠道页签，可在渠道行发送登录或退出",
    {
      pageId: "subjects",
      hash: "subjects?tab=channel",
      keywords: ["渠道", "登录", "退出", "承接关系", "ccm005", "会话", "渠道详情", "渠道状态"],
    },
  ),
  action(
    "subject-tab-branch",
    "机构参与者",
    "按渠道、9 位机构号、名称和状态检索 MEM.002 机构参与者主数据与下属交易员",
    '[data-guide="subject-tab-branch"]',
    "已切到机构参与者页签，点击任意一行可在右侧查看完整主数据、账户与交易员",
    {
      pageId: "subjects",
      hash: "subjects?tab=branch",
      keywords: [
        "机构参与者",
        "机构",
        "参与者",
        "直接参与者",
        "机构号",
        "交易员",
        "mem002",
        "mem003",
        "branch",
      ],
    },
  ),
  action(
    "subject-tab-history",
    "主数据变更历史",
    "按渠道、业务对象和报文编号查看主数据变更",
    '[data-guide="subject-tab-history"]',
    "已切到变更历史页签",
    {
      pageId: "subjects",
      hash: "subjects?tab=history",
      keywords: ["变更历史", "主数据", "mem002"],
    },
  ),
  action(
    "mem001",
    "广播 MEM001 渠道信息通知",
    "新增或变更渠道主数据，按全市场 999999 广播给所有直连渠道",
    '[data-guide="mem001"]',
    "点这个按钮填写被变更渠道信息并全市场广播 MEM001",
    { pageId: "subjects", keywords: ["mem001", "渠道通知", "渠道报备", "广播"] },
  ),
  action(
    "mem002",
    "广播 MEM002 机构参与者通知",
    "场务创建或修改 9 位机构参与者公开主数据，按全市场 999999 广播",
    '[data-guide="mem002"]',
    "点这个按钮填写机构参与者公开主数据并全市场广播 MEM002",
    { pageId: "subjects", keywords: ["mem002", "机构参与者通知", "机构广播", "广播"] },
  ),
  action(
    "mem003",
    "广播 MEM003 交易员信息通知",
    "创建或修改机构交易员用户，向非平台直连渠道 999999 广播",
    '[data-guide="mem003"]',
    "点这个按钮填写交易员信息并广播 MEM003",
    { pageId: "subjects", keywords: ["mem003", "交易员通知", "交易员", "广播"] },
  ),
  action(
    "mem004",
    "广播 MEM004 新原承接关系通知",
    "登记、变更或撤销机构参与者承接关系，按全市场 999999 广播",
    '[data-guide="mem004"]',
    "点这个按钮填写新原关系和生效日期并全市场广播 MEM004",
    { pageId: "subjects", keywords: ["mem004", "新原关系", "承接关系", "广播"] },
  ),
  action(
    "mem005",
    "下发 MEM005 创建修改机构通知",
    "定向向机构所属渠道下发含内部账号与管理员的全量机构通知，支持联动广播 MEM002",
    '[data-guide="mem005"]',
    "点这个按钮填写机构全量信息并定向下发 MEM005（可联动广播 MEM002）",
    { pageId: "subjects", keywords: ["mem005", "创建修改机构", "机构通知", "联动"] },
  ),
  action(
    "mem006",
    "上送 MEM006 机构参与者信息维护申请",
    "模拟渠道上送机构局部信息变更，走统一入站并返回 CIM001 及 MEM005/002",
    '[data-guide="mem006"]',
    "点这个按钮模拟渠道上送 MEM006 机构参与者维护申请",
    { pageId: "subjects", keywords: ["mem006", "机构维护", "上行", "机构变更"] },
  ),
  action(
    "mem007",
    "上送 MEM007 企业参与者信息维护申请",
    "模拟银行/非银/供应链渠道上送企业新增（CC00）、分项维护（CC01）或注销（CC02）",
    '[data-guide="mem007"]',
    "点这个按钮模拟渠道上送 MEM007 企业报备、分项维护或注销申请",
    { pageId: "subjects", keywords: ["mem007", "企业报备", "企业维护", "上行", "cc00", "cc01", "cc02"] },
  ),
  action(
    "ccm001",
    "发起 CCM001 营业日调整",
    "维护营业日与节假日日历，不推进业务日期",
    '[data-guide="ccm-ccm001"]',
    "点这张业务卡发起营业日调整通知",
    { pageId: "public-control", keywords: ["ccm001", "营业日", "节假日", "日历"] },
  ),
  action(
    "ccm002",
    "发起 CCM002 基础数据变更",
    "新增、变更或撤销公共基础数据",
    '[data-guide="ccm-ccm002"]',
    "点这张业务卡发起基础数据变更通知",
    { pageId: "public-control", keywords: ["ccm002", "基础数据", "公共数据"] },
  ),
  action(
    "ccm005",
    "发起 CCM005 登录/退出申请",
    "代表渠道发送 TM00 登录或 TM01 退出申请并接收 CCM.006 应答",
    '[data-guide="ccm-ccm005"]',
    "点这张业务卡选择渠道和登录/退出操作类型",
    { pageId: "public-control", keywords: ["ccm005", "ccm006", "登录", "退出", "会话", "tm00", "tm01"] },
  ),
  action(
    "ccm007",
    "发起 CCM007 强制退出",
    "强制指定渠道退出登录并把会话置为强制退出",
    '[data-guide="ccm-ccm007"]',
    "点这张业务卡选择渠道并填写退出原因",
    { pageId: "public-control", keywords: ["ccm007", "强制退出", "踢下线"] },
  ),
  action(
    "ccm008",
    "发起 CCM008 自由格式信息",
    "代表渠道上送点对点自由格式信息并转发接收方",
    '[data-guide="ccm-ccm008"]',
    "点这张业务卡填写发起方、接收方和正文",
    { pageId: "public-control", keywords: ["ccm008", "自由格式", "自由文本"] },
  ),
  action(
    "ccm009",
    "发起 CCM009 业务查询",
    "代表查询方上送业务查询并转发查复方",
    '[data-guide="ccm-ccm009"]',
    "点这张业务卡填写查询方、查复方、查询书号和内容",
    { pageId: "public-control", keywords: ["ccm009", "业务查询", "查询书"] },
  ),
  action(
    "ccm010",
    "发起 CCM010 业务查复",
    "关联原下行 CCM009 上送业务查复并转发查询方",
    '[data-guide="ccm-ccm010"]',
    "点这张业务卡选择原 CCM009 并填写查复内容",
    { pageId: "public-control", keywords: ["ccm010", "业务查复", "查复书"] },
  ),
  action(
    "ccm013",
    "发起 CCM013 数字证书绑定",
    "票交所下发证书，或渠道上送证书并取得 CIM001 确认",
    '[data-guide="ccm-ccm013"]',
    "点这张业务卡选择方向、渠道和证书变更类型",
    { pageId: "public-control", keywords: ["ccm013", "证书", "绑定", "pkcs7", "sm2"] },
  ),
  action(
    "ccm014",
    "发起 CCM014 故障通知",
    "向全市场广播渠道故障或恢复正常",
    '[data-guide="ccm-ccm014"]',
    "点这张业务卡填写状态变更类型和被通知渠道",
    { pageId: "public-control", keywords: ["ccm014", "故障", "广播", "fa00"] },
  ),
  action(
    "ccm013-certificates",
    "数字证书与 CCM013 绑定（渠道状态）",
    "按渠道查看 CCM013 证书绑定、登录会话与故障运行状态",
    "#ccm013-channel-certificates",
    "这里默认按渠道汇总展示证书绑定、登录和故障状态，点击渠道行可查看证书历史",
    { pageId: "public-control", keywords: ["证书面板", "绑定记录", "证书历史", "渠道状态", "登录状态", "故障状态"] },
  ),
  action(
    "security-pkm-001",
    "替渠道发 PKM.001 申请系统公钥",
    "代表业务办理渠道上送 PKM.001.001 获取系统加密公钥",
    '[data-guide="pkm-001"]',
    "点这里打开代发弹窗，替渠道上送 PKM.001.001 并查看 PKM.002 应答",
    { pageId: "security", keywords: ["pkm", "pkm001", "PKM.001", "申请系统公钥", "代发", "公钥申请"] },
  ),
  action(
    "security-pkm-003",
    "替渠道发 PKM.003 登记渠道公钥",
    "代表业务办理渠道上送 PKM.003.001 登记或轮换渠道加密公钥",
    '[data-guide="pkm-003"]',
    "点这里替渠道上送 PKM.003.001（支持自动生成 SM2 公钥或手动填写）",
    { pageId: "security", keywords: ["pkm", "pkm003", "PKM.003", "登记渠道公钥", "代发", "公钥登记"] },
  ),
  action(
    "security-pkm-register",
    "一键完成渠道 PKM 公钥登记",
    "串联替渠道发送 PKM.001 与 PKM.003，一次打通 PKM 门禁",
    '[data-guide="pkm-register"]',
    "点这里一键连续上送 PKM.001 与 PKM.003 完成渠道公钥登记",
    { pageId: "security", keywords: ["pkm", "一键登记", "公钥登记", "pkm001", "pkm003", "打通门禁"] },
  ),
  action(
    "security-pkm-004",
    "发起 PKM.004 系统密钥更新广播",
    "轮换系统 SM2 加密密钥并归档旧密钥，广播（999999）或点对点补发 PKM.004.001",
    '[data-guide="pkm-004"]',
    "点这里打开 PKM.004 弹窗，由票交所发起系统加密密钥更新广播或单渠道补发",
    { pageId: "security", keywords: ["pkm", "pkm004", "PKM.004", "密钥更新", "密钥轮换", "广播", "补发"] },
  ),
  action(
    "security-system-keys",
    "查看系统 SM2 密钥",
    "查看系统加解密/签名密钥对与公钥交付",
    '[data-guide="security-system-keys"]',
    "这里展示系统 SM2 密钥对，私钥默认遮罩",
    { pageId: "security", keywords: ["sm2", "系统密钥", "私钥", "公钥"] },
  ),
  action(
    "security-channel-keys",
    "渠道公钥登记",
    "查看渠道通过 PKM.003 上报的公钥及版本",
    "#pkm-channel-keys",
    "这里是渠道公钥登记和 PKM 报文来源",
    { pageId: "security", keywords: ["pkm", "渠道公钥", "公钥登记", "pkm003"] },
  ),
  action(
    "files-generate",
    "生成全部日终文件",
    "按当前查看的业务日期生成当日六类文件和完成标记",
    '[data-guide="files-generate"]',
    "点这里生成当日六类文件，重复生成会复用已有产物",
    { pageId: "reconciliation", keywords: ["生成文件", "日终文件", "完成标记", "六类文件"] },
  ),
  action(
    "files-upload",
    "上传外部对账文件",
    "拖拽或选择外部文件，自动识别类型与渠道并发起对账",
    '[data-guide="files-upload"]',
    "点这里打开上传弹层，自动识别附录类型、渠道号并预检本地基准",
    { pageId: "reconciliation", keywords: ["上传", "导入", "外部文件", "对账文件"] },
  ),
  action(
    "files-dates",
    "按业务日期浏览文件",
    "切换日期游标或最近有文件的日期",
    '[data-guide="files-dates"]',
    "点日期条切换要查看的业务日期",
    { pageId: "reconciliation", keywords: ["日期", "日期条", "最近有文件"] },
  ),
  action(
    "reconciliation-panel",
    "查看对账运行与差异",
    "按业务日期查看对账结果、字段级 Diff 差异与批量处理",
    '[data-guide="reconciliation-tab"]',
    "点这里切到对账运行标签，点击任意运行查看字段级 Diff",
    { pageId: "reconciliation", keywords: ["对账", "差异", "对账结果", "diff"] },
  ),
  action(
    "files-external-api",
    "外部文件拉取接口联调",
    "复制外部系统拉取清单与下载 curl 命令及 SHA-256 校验清单",
    '[data-guide="files-external-api"]',
    "点这里切到外部拉取联调标签，直接复制 curl 命令与校验摘要",
    { pageId: "reconciliation", keywords: ["curl", "外部拉取", "sha256", "external", "接口联调"] },
  ),
  action(
    "verify-inbound-signature",
    "入站报文验签开关",
    "控制 CCM.013.002、PKM.001.001、PKM.003.001 是否执行密码学验签（内网无加密机时可关闭）",
    '[data-guide="verify-inbound-signature"]',
    "点这个开关开启或关闭三类入站报文的密码学验签，关闭后立即全局生效",
    {
      pageId: "parameter-config",
      keywords: [
        "验签",
        "签名",
        "加密机",
        "ccm013",
        "pkm001",
        "pkm003",
        "pkcs7",
        "sm2",
        "参数",
      ],
    },
  ),
  action(
    "require-certificate-binding",
    "数字证书绑定门禁开关",
    "控制未通过 CCM.013 绑定数字证书的渠道是否禁止登录与办理业务",
    '[data-guide="require-certificate-binding"]',
    "点这个开关开启或关闭数字证书绑定门禁（位于登录与 PKM 门禁之前）",
    {
      pageId: "parameter-config",
      keywords: ["证书门禁", "数字证书", "ccm013", "certificate_not_bound", "参数"],
    },
  ),
  action(
    "require-login",
    "渠道登录门禁开关",
    "控制未登录渠道的业务报文是否直接拒绝",
    '[data-guide="require-login"]',
    "点这个开关开启或关闭登录门禁",
    { pageId: "parameter-config", keywords: ["登录门禁", "登录", "not_logged_in", "参数"] },
  ),
  action(
    "trade-validation-mode",
    "贸易背景校验模式",
    "切换 CIM.031 贸易信息登记的校验强度并设置跟单信息上限",
    '[data-guide="trade-validation-mode"]',
    "选 OFF、BASIC 或 STRICT，保存后立即生效",
    {
      pageId: "parameter-config",
      keywords: ["贸易背景", "贸易信息", "CIM.031", "校验模式", "跟单上限"],
    },
  ),
  action(
    "automation-day-end",
    "日终自动批处理开关",
    "控制每日到点自动执行七项日终任务（含切日）",
    '[data-guide="automation-day-end"]',
    "点这个开关开启或关闭日终自动批处理",
    { pageId: "parameter-config", keywords: ["自动日终", "自动批处理", "定时任务"] },
  ),
  action(
    "flow-motion",
    "开启/关闭流程流向动效",
    "控制业务流程展示页箭头流动和光点动画",
    ".flow-motion-toggle",
    "点这里切换流向动效，关闭后保留选中高亮",
    { pageId: "business-flows", keywords: ["动效", "动画", "箭头", "流向"] },
  ),
  action(
    "flow-tabs",
    "浏览业务流程目录",
    "按 CCM/PKM/NES/MEM/PAM 分类查看流程",
    ".flow-tabs",
    "这里按分类列出可用流程，点击切换",
    { pageId: "business-flows", keywords: ["流程目录", "分类", "流程标签", "pam"] },
  ),
  action(
    "flow-pam",
    "查看 PAM 主动管理流程",
    "查看 PAM.001 申请、PAM.002 维护、PAM.003 权限维护及 PAM.004 下行通知时序",
    ".flow-tabs",
    "已切到 PAM 主动管理类，可在这里切换 PAM.001 / PAM.002 / PAM.003 流程",
    {
      pageId: "business-flows",
      hash: "business-flows?flow=PAM.001",
      keywords: [
        "pam",
        "pam001",
        "pam002",
        "pam003",
        "pam004",
        "pam.001",
        "pam.002",
        "pam.003",
        "pam.004",
        "主动管理",
        "主动管理流程",
        "主动管理通知",
        "主办账户",
      ],
    },
  ),
  action(
    "chaos-create-rule",
    "注入混沌工程故障规则",
    "在混沌故障注入台配置延迟、乱序、幂等轰炸、瞬断、假超时、强制拒收或渠道突袭",
    '[data-guide="chaos-create-form"]',
    "在顶部锁定演练靶标后，点击场景卡片一键注入或点击微调展开渐进参数抽屉",
    {
      pageId: "chaos-studio",
      hash: "chaos-studio",
      keywords: [
        "混沌",
        "故障注入",
        "乱序",
        "幂等轰炸",
        "假超时",
        "强制拒收",
        "渠道突袭",
        "chaos",
      ],
    },
  ),
  action(
    "chaos-emergency-stop",
    "混沌工程一键全部熔断",
    "立即停用全部活跃混沌故障规则，恢复共享环境正常流量",
    '[data-guide="chaos-emergency-stop"]',
    "点击右上角红色「一键全部熔断」按钮即可瞬时停用全部活跃混沌规则",
    {
      pageId: "chaos-studio",
      hash: "chaos-studio",
      keywords: ["熔断", "紧急熔断", "关闭混沌", "停止演练", "emergency-stop"],
    },
  ),
  action(
    "ai-hub-tier1",
    "复制 MCP / OpenAPI 接入配置",
    "复制 Streamable HTTP / SSE MCP 客户端 JSON 或导出 OpenAPI 3.0 Schema",
    '[data-guide="ai-hub-tier1"]',
    "在左侧「第 1 档」卡片切换 Streamable HTTP 或 Legacy SSE 后一键复制 JSON 配置",
    {
      pageId: "ai-hub",
      hash: "ai-hub",
      keywords: ["mcp", "sse", "openapi", "cursor", "cline", "ai接入", "streamable"],
    },
  ),
  action(
    "ai-hub-tier2",
    "下载 SKILL.md 与零依赖 AI CLI 脚本",
    "获取动态 SKILL.md 手册、Windows PowerShell 与 Bash 零依赖命令行脚本",
    '[data-guide="ai-hub-tier2"]',
    "在右侧「第 2 档」卡片可直接下载或预览 SKILL.md、cpes-ai.ps1 和 cpes-ai.sh",
    {
      pageId: "ai-hub",
      hash: "ai-hub",
      keywords: ["skill", "skill.md", "cli", "cpes-ai", "deepseek", "powershell", "bash"],
    },
  ),
  action(
    "ai-hub-tools",
    "在线试跑 AI 聚合与原子工具",
    "在浏览器中直接检索、查看 Schema 并试跑任意查询/造票/时空机/混沌/协议助手工具",
    '[data-guide="ai-hub-tools"]',
    "选中左侧工具并在右侧编辑 JSON 参数后点击「立即试跑」即可查看结果与审计 ID",
    {
      pageId: "ai-hub",
      hash: "ai-hub",
      keywords: ["ai工具", "试跑", "查询工具", "mcp tools", "cpes_query"],
    },
  ),
  action(
    "notification-scenarios",
    "查看 CIM.018 / CIM.019 通知场景",
    "按 AR/NT 场景码查看两个通用通知报文的触发点、通知对象和字段口径",
    ".flow-view-switch",
    "已切到通知场景视图，可按报文、触发类型和接入状态筛选",
    {
      pageId: "business-flows",
      hash: "business-flows?view=notifications",
      keywords: [
        "cim018",
        "cim019",
        "cim.018",
        "cim.019",
        "通知场景",
        "通用业务通知",
        "票据信息变更通知",
        "AR",
        "NT",
        "场景矩阵",
      ],
    },
  ),
  action(
    "split-workspace",
    "开启双屏磁吸分屏工作台",
    "左右双活并行操作，支持 6 套 CPES 联调黄金组合、中轴磁吸停靠（35%/50%/65%）与跨屏联动",
    '[data-guide="split-workspace-trigger"]',
    "点击顶栏「双屏」按钮即可一键展开双屏磁吸分屏工作台或选择黄金组合",
    {
      pageId: "messages",
      hash: "messages",
      keywords: [
        "双屏",
        "分屏",
        "磁吸",
        "双屏工作台",
        "黄金组合",
        "并排联调",
        "split",
      ],
    },
  ),
];

const KIND_ORDER = { page: 0, action: 1, flow: 2, scenario: 3, data: 4 };

export const SEARCH_KIND_LABELS = {
  page: "页面",
  action: "功能",
  flow: "流程",
  scenario: "通知场景",
  data: "数据入口",
};

const DEFAULT_ENTRY_IDS = [
  "page:day-end",
  "action:day-end-execute",
  "page:messages",
  "page:bills",
  "page:public-control",
  "page:business-flows",
];

// 供调试脚本和后续测试枚举全部静态条目；搜索本身仍走 searchEntries。
export const SEARCH_ENTRIES = [...PAGE_ENTRIES, ...ACTION_ENTRIES];
const ALL_STATIC_ENTRIES = SEARCH_ENTRIES;

function compactCode(value) {
  return String(value ?? "")
    .replace(/[^A-Z0-9]/gi, "")
    .toUpperCase();
}

function buildFlowEntries(term) {
  const normalized = term.replace(/\s+/g, "").toUpperCase();
  const normalizedCompact = compactCode(normalized);
  if (normalized.length < 3) return [];
  const matched = BUSINESS_FLOW_CATALOG.filter(
    (flow) => flow.status === "available",
  ).filter((flow) => {
    const code = String(flow.code ?? "").toUpperCase();
    const shortCode = String(flow.shortCode ?? "")
      .replace(/\s+/g, "")
      .toUpperCase();
    const category = flowCategoryKey(flow).toUpperCase();
    const relatedCodes = (flow.relatedCodes ?? []).map((item) =>
      String(item ?? "").toUpperCase(),
    );
    const matchesCode = (candidate) => {
      if (!candidate) return false;
      const candidateCompact = compactCode(candidate);
      return (
        candidate.startsWith(normalized) ||
        normalized.startsWith(candidate) ||
        (normalizedCompact.length >= 3 &&
          candidateCompact &&
          (candidateCompact.startsWith(normalizedCompact) ||
            normalizedCompact.startsWith(candidateCompact)))
      );
    };
    return (
      matchesCode(code) ||
      matchesCode(shortCode) ||
      category === normalizedCompact ||
      relatedCodes.some(matchesCode) ||
      flow.label.includes(term)
    );
  });
  return matched.slice(0, 4).map((flow) => {
    const relatedKeywords = (flow.relatedCodes ?? []).flatMap((item) => {
      const upper = String(item ?? "").toUpperCase();
      const compact = compactCode(upper);
      const shortPrefix = upper.split(".").slice(0, 2).join(".");
      return [upper, compact, shortPrefix, compactCode(shortPrefix)];
    });
    const hasRelated = (flow.relatedCodes ?? []).length > 0;
    return {
      id: `flow:${flow.id}`,
      kind: "flow",
      label: `${flow.label}（${flow.shortCode}）`,
      description: hasRelated
        ? `${flow.summary}`
        : flow.summary,
      pageId: "business-flows",
      hash: `business-flows?flow=${encodeURIComponent(flow.id)}`,
      path: pagePath("business-flows"),
      keywords: [
        flow.code,
        compactCode(flow.code),
        flow.shortCode,
        compactCode(flow.shortCode),
        flowCategoryKey(flow),
        flow.label,
        ...relatedKeywords,
      ],
      guide: { target: ".flow-hero", hint: "已打开这条流程，可继续选步骤查看字段" },
      baseScore: 150,
    };
  });
}

/**
 * 按 AR/NT 场景码或场景名称生成通知场景入口。
 *
 * <p>实现要点：输入两位以上时按场景码前缀、规范名称、模拟器口径和触发点匹配；
 * 结果直接深链到业务流程展示的通知场景视图并选中该场景。
 *
 * @param {string} term 用户输入的搜索词。
 * @returns {Array<object>} 最多 4 条通知场景入口。
 */
function buildScenarioEntries(term) {
  const normalized = term.replace(/\s+/g, "").toUpperCase();
  if (normalized.length < 2) return [];
  const matched = NOTIFICATION_SCENARIOS.filter((scenario) => {
    const code = scenario.code.toUpperCase();
    return (
      code.startsWith(normalized) ||
      scenario.officialName.includes(term) ||
      String(scenario.simulatorName ?? "").includes(term) ||
      scenario.triggerLabel.includes(term)
    );
  });
  return matched.slice(0, 4).map((scenario) => ({
    id: `scenario:${scenario.code}`,
    kind: "scenario",
    label: `${scenario.code} ${scenario.officialName}`,
    description: `${
      scenario.messageCode === "CIM.018.001"
        ? "CIM.018 通用业务通知"
        : "CIM.019 票据信息变更通知"
    } · ${scenario.triggerLabel}`,
    pageId: "business-flows",
    hash: `business-flows?view=notifications&scenario=${scenario.code}`,
    path: pagePath("business-flows"),
    keywords: [scenario.code, scenario.officialName, scenario.messageCode],
    guide: {
      target: ".notification-workspace",
      hint: "已选中该通知场景，右侧显示触发条件、通知对象与字段口径",
    },
    baseScore: 155,
  }));
}

function buildDataEntries(term) {  const digits = term.replace(/\s+/g, "");
  if (!/^\d+$/.test(digits)) return [];
  const entries = [];
  // 票交所口径：票据包号固定 30 位，首位 5/6/7/8 都是有效票种标识；
  // 消息 ID 目前是 33 位，按 30-40 位兼容不同环境。
  if (digits.length === 30 && ["5", "6", "7", "8"].includes(digits[0])) {
    entries.push({
      id: `data:bill:${digits}`,
      kind: "data",
      label: "在报文查询中查看该票据",
      description: `票据包号 ${digits}`,
      pageId: "messages",
      hash: `messages?packageNo=${digits}`,
      path: pagePath("messages"),
      keywords: [digits],
      guide: {
        target: '[data-guide="message-filters"]',
        hint: "已按票据包号筛选，列表会显示引用该票的报文",
      },
      baseScore: 170,
    });
    entries.push({
      id: `data:bill-ledger:${digits}`,
      kind: "data",
      label: "在票据查询中查看该票据",
      description: `票据包号 ${digits}`,
      pageId: "bills",
      hash: `bills?packageNo=${digits}`,
      path: pagePath("bills"),
      keywords: [digits],
      guide: {
        target: '[data-guide="bill-filters"]',
        hint: "已按票据包号筛选票据台账",
      },
      baseScore: 160,
    });
  } else if (digits.length >= 30 && digits.length <= 40) {
    entries.push({
      id: `data:message:${digits}`,
      kind: "data",
      label: "按消息 ID 查看报文",
      description: `消息 ID ${digits}`,
      pageId: "messages",
      hash: `messages?messageId=${digits}`,
      path: pagePath("messages"),
      keywords: [digits],
      guide: {
        target: '[data-guide="message-filters"]',
        hint: "已按消息 ID 筛选，列表会显示对应报文",
      },
      baseScore: 170,
    });
    entries.push({
      id: `data:exception:${digits}`,
      kind: "data",
      label: "在异常处理中查找该消息 ID",
      description: `协议异常消息 ID ${digits}`,
      pageId: "exceptions",
      hash: `exceptions?messageId=${digits}`,
      path: pagePath("exceptions"),
      keywords: [digits],
      guide: {
        target: ".failure-panel",
        hint: "已按消息 ID 筛选协议异常（若报文在协议层失败会出现在这里）",
      },
      baseScore: 162,
    });
    entries.push({
      id: `data:downlink:${digits}`,
      kind: "data",
      label: "在异步下行中追踪该消息 ID",
      description: `下行 Outbox 任务消息 ID ${digits}`,
      pageId: "downlinks",
      hash: `downlinks?messageId=${digits}`,
      path: pagePath("downlinks"),
      keywords: [digits],
      guide: {
        target: ".downlink-filter-bar",
        hint: "已按消息 ID 筛选对应异步下行投递任务",
      },
      baseScore: 165,
    });
  }
  if (digits.length === 6) {
    entries.push({
      id: `data:channel:${digits}`,
      kind: "data",
      label: "在业务主体中查看该渠道",
      description: `渠道代码 ${digits}`,
      pageId: "subjects",
      hash: `subjects?channel=${digits}`,
      path: pagePath("subjects"),
      keywords: [digits],
      guide: {
        target: '[data-guide="subject-tab-channel"]',
        hint: "已切到渠道与承接关系并带入该渠道",
      },
      baseScore: 170,
    });
  }
  return entries;
}

function scoreEntry(entry, tokens) {
  const label = entry.label.toLowerCase();
  const keywords = (entry.keywords ?? []).map((item) =>
    String(item ?? "").toLowerCase(),
  );
  const path = String(entry.path ?? "").toLowerCase();
  const description = String(entry.description ?? "").toLowerCase();
  let score = entry.baseScore ?? 0;
  for (const token of tokens) {
    if (label === token) score += 120;
    else if (label.startsWith(token)) score += 90;
    else if (label.includes(token)) score += 70;
    else if (keywords.some((item) => item === token)) score += 60;
    else if (keywords.some((item) => item.includes(token))) score += 45;
    else if (path.includes(token)) score += 25;
    else if (description.includes(token)) score += 12;
    else return null;
  }
  return score;
}

/**
 * 返回按“页面 → 功能 → 流程 → 数据入口”分组排序的搜索结果。
 * 空查询返回常用入口，便于直接键盘选择。
 */
export function searchEntries(query) {
  const term = String(query ?? "").trim();
  if (!term) {
    return DEFAULT_ENTRY_IDS.map((id) =>
      ALL_STATIC_ENTRIES.find((entry) => entry.id === id),
    ).filter(Boolean);
  }
  const tokens = term.toLowerCase().split(/\s+/).filter(Boolean);
  const dynamic = [
    ...buildDataEntries(term),
    ...buildFlowEntries(term),
    ...buildScenarioEntries(term),
  ];
  const seen = new Set();
  const scored = [...dynamic, ...ALL_STATIC_ENTRIES]
    .map((entry) => {
      if (seen.has(entry.id)) return null;
      seen.add(entry.id);
      const score = scoreEntry(entry, tokens);
      return score === null ? null : { ...entry, score };
    })
    .filter(Boolean);
  // 固定按“页面 → 功能 → 流程 → 通知场景 → 数据入口”分组，组内按匹配分排序；
  // 多类别同时命中时保留各类别基础配额，避免大量功能项（如 CCM/NES）把流程与场景挤出结果集。
  const MAX_RESULTS = 12;
  const byKind = new Map();
  for (const item of scored) {
    const list = byKind.get(item.kind) ?? [];
    list.push(item);
    byKind.set(item.kind, list);
  }
  for (const list of byKind.values()) {
    list.sort(
      (left, right) =>
        right.score - left.score || left.label.localeCompare(right.label, "zh"),
    );
  }
  const orderedKinds = Array.from(byKind.keys()).sort(
    (left, right) => (KIND_ORDER[left] ?? 9) - (KIND_ORDER[right] ?? 9),
  );
  const baseQuota = { page: 2, action: 4, flow: 4, scenario: 2, data: 2 };
  const picked = [];
  const pickedIds = new Set();
  for (const kind of orderedKinds) {
    const quota =
      orderedKinds.length > 1 ? (baseQuota[kind] ?? 2) : MAX_RESULTS;
    for (const item of (byKind.get(kind) ?? []).slice(0, quota)) {
      if (picked.length < MAX_RESULTS && !pickedIds.has(item.id)) {
        picked.push(item);
        pickedIds.add(item.id);
      }
    }
  }
  if (picked.length < MAX_RESULTS) {
    for (const kind of orderedKinds) {
      for (const item of byKind.get(kind) ?? []) {
        if (picked.length >= MAX_RESULTS) break;
        if (!pickedIds.has(item.id)) {
          picked.push(item);
          pickedIds.add(item.id);
        }
      }
    }
  }
  return picked.sort(
    (left, right) =>
      (KIND_ORDER[left.kind] ?? 9) - (KIND_ORDER[right.kind] ?? 9) ||
      right.score - left.score ||
      left.label.localeCompare(right.label, "zh"),
  );
}
