/**
 * 对外汇报剧场模式（Demo Storyteller）内置 3 套 CPES 汇报剧本定义。
 *
 * <p>设计原则：
 * - 默认「只读导览」零写库，完全安全用于任何演示环境；
 * - 演示者主动开启「⚡ 实弹演练」后，带 `liveAction` 的幕次会真实调用后端场景造票接口生成带 `[剧场演示]`
 *   标记的真实票据，并在后续幕次直接展示这张刚诞生票据的票样、血缘星图与报文泳道。
 */

export const DEMO_STORYBOARDS = [
  {
    id: "bill-lifecycle",
    name: "一张电票的一生",
    badge: "全链路闭环",
    durationHint: "约 3 分钟",
    description:
      "从票交所营业状态、场景签发拆分、高仿真电票票样、血缘星图到实景泳道与智能染色，一站展示核心业务闭环。",
    steps: [
      {
        id: "bl-1-overview",
        chapter: "开场总览",
        title: "CPES 电票仿真底座 · 营业态势一览",
        caption:
          "真实模拟上海票交所营业日期、SS00/SS01 营业阶段与四级智能分流底座，支持 59 类入站报文与 PostgreSQL/达梦/高斯多库运行。",
        notes:
          "开场可指向顶部营业日徽标与智能分流状态，强调系统已完整覆盖电票全生命周期、转贴现、再贴现、安全准入与日终清算。",
        pageId: "bills",
        spotlightSelector: ".topbar",
        action: "closeModals",
      },
      {
        id: "bl-2-factory",
        chapter: "场景签发",
        title: "场景造票工厂 · 秒级编排复杂电票链路",
        caption:
          "通过自然语言配方或可视化步骤编排，数秒内完成「出票→承兑→收票→多手背书→等额/不等额拆票」，零手工拼装 XML。",
        notes:
          "若已开启右上角「实弹演练」，本幕可点击「⚡ 现场生票」实时调用 /api/scenario-factory/runs 签发一张带 [剧场演示] 标记的真实拆票链路。",
        pageId: "scenario-factory",
        spotlightSelector: ".sf-page, .panel",
        action: "closeModals",
        liveAction: {
          label: "⚡ 现场签发一张拆票演示票",
          type: "FORGE_DEMO_BILL",
        },
      },
      {
        id: "bl-3-specimen",
        chapter: "票面鉴赏",
        title: "高仿真 CPES 2.0 电子票据票样",
        caption:
          "自动拉起实体电票票样：完整呈现 30 位票据包号、12 位子票区间、出票/承兑/收款/持票各方信息及实时权利状态。",
        notes:
          "向观众展示实体票样的清晰度和业务要素完整性，突出支持部分拆分与子票区间精确计量（每份 0.01 元）。",
        pageId: "bills",
        spotlightSelector: ".bill-specimen-dialog",
        action: "openLatestBillSpecimen",
      },
      {
        id: "bl-4-genealogy",
        chapter: "血缘星图",
        title: "拆票血缘星图 · 子票区间严格不合并",
        caption:
          "可视化呈现母票到各次拆分、背书、退回/拒付后的完整血缘树，严格遵循 CPES 2.0 拆票退回不合并规范。",
        notes:
          "可关闭聚光灯直接拖动/缩放星图节点，演示如何一眼排查复杂拆分链中每张子票的去向与余额。",
        pageId: "bills",
        spotlightSelector: ".bill-genealogy-dialog, .dialog-card",
        action: "openLatestBillGenealogy",
      },
      {
        id: "bl-5-swimlane",
        chapter: "报文泳道",
        title: "实景报文链路泳道 · 191B 头与国密透视",
        caption:
          "按消息对话链自动还原「外部渠道 → 票交所引擎 → 对手渠道」每一跳的同步回执与异步下行，支持 191 字节矩阵与 SM2 X 光验签。",
        notes:
          "重点强调研发联调排障效率：一条链就能看清原报文、CIM.001 受理确认、CIM.003/019/025 通知与 CAS.001 清算。",
        pageId: "messages",
        spotlightSelector: ".gt-modal-card",
        action: "openLatestMessageTrace",
      },
      {
        id: "bl-6-smart-routing",
        chapter: "多人联调",
        title: "四级同渠道智能染色 · 多人联调零串台",
        caption:
          "按「① 票据认领 → ② 血缘自动染色 → ③ 报文/业务分流 → ④ 渠道/默认」四级管道精准回推各自开发机，谁发起回推给谁。",
        notes:
          "收官呼应团队研发提效：多人共用同一外部渠道号也能互不抢收下行，配合工作站人名名片与荣誉榜提升团队协作体验。",
        pageId: "downlinks",
        hash: "downlinks?routingTab=workstations",
        spotlightSelector: ".downlink-panel",
        action: "closeModals",
      },
    ],
  },
  {
    id: "trade-and-dvp",
    name: "交易与 DVP 清算",
    badge: "交易闭环",
    durationHint: "约 2.5 分钟",
    description:
      "聚焦票交所交易卷（CES.001–037）、人行再贴现、36 条业务流程图谱、日终对账与双屏磁吸实战联动。",
    steps: [
      {
        id: "td-1-transfer",
        chapter: "转贴现竞技台",
        title: "转贴现与回购全覆盖（CES.001–037）",
        caption:
          "支持转贴现、质押式/买断式回购对话报价、意向询价、点击成交与匿名点击，实时试算应付利息、首期/到期结算金额与收益率。",
        notes:
          "强调完全对齐 CPES V1.4 代码表（TDD01/02、CRD01/02、TT01–03）与质押回购公式，成交即触发 CAS.001 DVP 清算。",
        pageId: "trade-transfer",
        spotlightSelector: ".trade-console-page, .panel",
        action: "closeModals",
      },
      {
        id: "td-2-rediscount",
        chapter: "人行再贴现",
        title: "再贴现质押/买断与人行额度管控",
        caption:
          "内置虚拟人行审批与退回流程，实时校验再贴现授信余额与月度发生额，自动联动质押解除与买断所有权转移。",
        notes:
          "可演示 CES.020–027 全流程及 CES.026 额度控制通知，覆盖银行同业与人行交互核心场景。",
        pageId: "rediscount",
        spotlightSelector: ".trade-console-page, .panel",
        action: "closeModals",
      },
      {
        id: "td-3-flows",
        chapter: "流程图谱",
        title: "36 条业务流程图谱 & AR/NT 通知矩阵",
        caption:
          "内置全量业务交互图谱与 27 个 CIM.018/019 通知场景矩阵，并与后端 MCP 知识库实时同源，随时指导新人与联调对齐。",
        notes:
          "点击图谱中任意通知节点即可直达对应 AR/NT 场景说明，把规范文档变成活的交互地图。",
        pageId: "business-flows",
        spotlightSelector: ".flow-hero, .panel",
        action: "closeModals",
      },
      {
        id: "td-4-dayend",
        chapter: "日终与对账",
        title: "日终多阶段流水线 · 切日与 10-7/10-8 文件",
        caption:
          "支持到期自动提示付款、回购到期解押、超时报价清理、营业切日广播及 6 类渠道级日终对账文件生成与下载。",
        notes:
          "强调工作日历与周末假日顺延逻辑，让联调环境随时可以做跨日、到期、逾期与对账测试。",
        pageId: "day-end",
        spotlightSelector: ".day-end-page, .panel",
        action: "closeModals",
      },
      {
        id: "td-5-split",
        chapter: "双屏联动秀",
        title: "双屏磁吸工作台 · 左侧发单右侧秒看下行",
        caption:
          "一键开启金融终端级双屏分屏：左侧操作业务发起或交易报价，右侧实时观测异步下行队列与染色路由命中，拖动中轴磁吸停靠。",
        notes:
          "本幕已自动为您切入「业务发起 + 异步下行」双屏黄金组合，可现场拖动中轴展示 35%/50%/65% 磁吸效果。",
        pageId: "business-initiation",
        splitRightPage: "downlinks",
        spotlightSelector: '[data-guide="split-workspace-shell"]',
        action: "closeModals",
      },
    ],
  },
  {
    id: "security-and-resilience",
    name: "国密安全与混沌演练",
    badge: "架构深度",
    durationHint: "约 2.5 分钟",
    description:
      "展示国密 SM2/PKCS#7 三门禁、CCM 公共控制、混沌工程故障注入、高吞吐压测与 AI MCP 知识中枢。",
    steps: [
      {
        id: "sr-1-security",
        chapter: "国密三门禁",
        title: "SM2 数字证书 · 渠道登录 · PKM 公钥注册",
        caption:
          "内置真实 SM2 密钥对生成与 GM/T 0010 PKCS#7 签名验签，默认开启三道安全准入门禁，还原真实票交所安全接入体验。",
        notes:
          "可重点介绍证书绑定（CCM.013）、渠道登录（CCM.005）与 PKM 密钥轮换（PKM.001–003）全闭环。",
        pageId: "security",
        spotlightSelector: ".security-workspace, .panel",
        action: "closeModals",
      },
      {
        id: "sr-2-ccm",
        chapter: "公共控制",
        title: "CCM 市场广播 · 强退 · 自由格式与查询查复",
        caption:
          "支持营业日历与系统参数单播/999999 全市场广播、异常渠道强制退出登录、点对点自由格式及业务查询查复协同。",
        notes:
          "适合演示外部系统如何应对票交所主动下发的各类管控通知与故障广播（CCM.014）。",
        pageId: "public-control",
        spotlightSelector: ".public-control-workspace, .panel",
        action: "closeModals",
      },
      {
        id: "sr-3-chaos",
        chapter: "混沌工程",
        title: "混沌故障注入台 · 隔离演练与一键熔断",
        caption:
          "支持 7 类网络与业务故障注入（延迟、丢包、错签、超时、乱序、重复投递），严格作用域隔离 + TTL 自动熔断 + 顶栏一键紧急熔断。",
        notes:
          "突出高可用演练安全性：故障仅影响绑定渠道/包号，绝不误伤团队其他同事的正常联调。",
        pageId: "chaos-studio",
        spotlightSelector: ".cs-page, .panel",
        action: "closeModals",
      },
      {
        id: "sr-4-loadtest",
        chapter: "洪峰压测",
        title: "压测造票与下行洪峰观测",
        caption:
          "一键并发造票与突发下行洪峰发压，验证下游系统在批处理高峰与高并发回调下的消费吞吐与幂等抗压能力。",
        notes:
          "结合游标分页与水位线零负载探针架构，即使库内数万条报文和任务，控制台依旧丝滑流畅。",
        pageId: "load-test",
        spotlightSelector: ".lt-page, .panel",
        action: "closeModals",
      },
      {
        id: "sr-5-aihub",
        chapter: "AI 赋能",
        title: "AI 接入中心 · 内置 CPES 规范 MCP 服务",
        caption:
          "内置 311 篇 CPES 规范文档、572 条附录代码与 36 条流程图谱，通过标准 MCP 协议让 IDE 里的 AI 助手直接查规范、查报文、造场景。",
        notes:
          "以此收官，展现仿真器不仅是测试工具，更是团队级 AI 研发提效基础设施。",
        pageId: "ai-hub",
        spotlightSelector: ".ai-hub-page, .panel",
        action: "closeModals",
      },
    ],
  },
];

export function resolveStoryboardById(id) {
  return DEMO_STORYBOARDS.find((item) => item.id === id) ?? DEMO_STORYBOARDS[0];
}

export function clampStepIndex(storyboard, index) {
  const count = storyboard?.steps?.length ?? 0;
  if (count <= 0) return 0;
  return Math.max(0, Math.min(count - 1, Math.floor(Number(index) || 0)));
}
