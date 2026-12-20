// 成就徽章目录：记录开发与联调过程中的关键里程碑，按工位 IP 与服务端同步。
//
// 每个徽章 id 一旦发布不可改名，以保证已有工位记录与 localStorage 100% 兼容。
// category 用于徽章墙按业务域分组筛选；progress 用于单阶或多阶进度型徽章。

export const ACHIEVEMENT_CATEGORIES = [
  { id: "all", label: "全部分组" },
  { id: "bill", label: "票据流转" },
  { id: "security", label: "安全与准入" },
  { id: "compliance", label: "风控与合规" },
  { id: "ops", label: "联调与运维" },
  { id: "hidden", label: "隐藏彩蛋" },
];

export const ACHIEVEMENT_RANK_TIERS = [
  { min: 25, title: "CPES 架构师", tone: "master", hint: "全收集达成，全链路能力已尽数通关" },
  { min: 17, title: "首席联调官", tone: "gold", hint: "已覆盖绝大多数核心票据与安全场景" },
  { min: 11, title: "业务专家", tone: "teal", hint: "票据流转、风控与运维已驾轻就熟" },
  { min: 5, title: "联调熟手", tone: "blue", hint: "已走通多条基础联调链路" },
  { min: 0, title: "票据新手", tone: "slate", hint: "继续探索，点亮更多业务里程碑" },
];

export function resolveAchievementRank(unlockedCount) {
  for (const rank of ACHIEVEMENT_RANK_TIERS) {
    if (unlockedCount >= rank.min) return rank;
  }
  return ACHIEVEMENT_RANK_TIERS[ACHIEVEMENT_RANK_TIERS.length - 1];
}

export const ACHIEVEMENT_BADGES = [
  // ==================== 票据流转 ====================
  {
    id: "first-business",
    category: "bill",
    name: "业务初体验",
    iconKey: "ticket",
    accent: "#2563eb",
    description: "成功发起第一笔票据业务。",
    hint: "在“业务办理 → 票据业务发起”页发起任意一笔业务",
  },
  {
    id: "first-issue",
    category: "bill",
    name: "首单出票",
    iconKey: "receipt",
    accent: "#0284c7",
    description: "成功登记第一张 CPES 电票。",
    hint: "在“业务办理 → 票据业务发起”发起一张出票登记（NES.001）",
  },
  {
    id: "three-in-one",
    category: "bill",
    name: "三合一通关",
    iconKey: "rocket",
    accent: "#7c3aed",
    description: "一次完成出票、提示承兑和提示收票三连。",
    hint: "在“业务办理 → 票据业务发起”使用“三合一出票”并全部完成",
  },
  {
    id: "split-master",
    category: "bill",
    name: "拆票达人",
    iconKey: "split",
    accent: "#d97706",
    description: "用部分金额拆出一张子票。",
    hint: "在背书、贴现、质押或解质押中使用部分金额拆包",
  },
  {
    id: "business-all-rounder",
    category: "bill",
    name: "业务全能手",
    iconKey: "compass",
    accent: "#0f766e",
    description: "累计覆盖多种票据业务发起动作，从入门一路进阶至全业务大师。",
    hint: "在“业务办理 → 票据业务发起”累计发起 5 / 10 / 16 种不同业务动作",
    progress: {
      mode: "steps",
      target: 5,
      tiers: [
        {
          min: 5,
          tier: 1,
          name: "业务全能手",
          label: "初阶",
          accent: "#0f766e",
          description: "已覆盖 5 种以上票据业务动作，继续向 10 种进阶。",
        },
        {
          min: 10,
          tier: 2,
          name: "业务多面手",
          label: "高阶",
          accent: "#2563eb",
          description: "已覆盖 10 种以上票据业务动作，距离全业务大师仅一步之遥。",
        },
        {
          min: 16,
          tier: 3,
          name: "全业务大师",
          label: "大师",
          accent: "#d97706",
          description: "16 项票据业务动作全部通关，进阶为全业务大师。",
        },
      ],
      maxTarget: 16,
      unit: "项业务",
    },
  },
  {
    id: "bill-lifecycle-master",
    category: "bill",
    name: "票据闭环大师",
    iconKey: "lifecycle",
    accent: "#059669",
    radiantGold: true,
    description: "见证并完成一张票据从签发到最终结清的全生命周期闭环。",
    hint: "完成一笔票据结清（提示付款/主动付款/追索清偿）或在票据查询查看已结清票据",
  },

  // ==================== 安全与准入 ====================
  {
    id: "security-gate-master",
    category: "security",
    name: "安全三门禁通关",
    iconKey: "gate",
    accent: "#1d4ed8",
    radiantGold: true,
    description: "完整打通数字证书绑定、渠道登录与 PKM 公钥登记三级安全门禁。",
    hint: "依次完成 CCM.013 绑证、CCM.005 登录与 PKM.001/003 公钥登记",
    progress: {
      mode: "steps",
      target: 3,
      maxTarget: 3,
      unit: "项门禁",
      stepLabels: {
        cert: "CCM.013 绑证",
        login: "CCM.005 登录",
        pkm: "PKM 公钥登记",
      },
    },
  },
  {
    id: "key-rotator",
    category: "security",
    name: "密钥轮换官",
    iconKey: "keyRotate",
    accent: "#0369a1",
    description:
      "成功完成一次渠道加密公钥轮换（PKM.003 版本 ≥ v2）或系统加密密钥轮换（PKM.004）。",
    hint: "在“仿真控制 → 安全控制”发起 PKM.003 渠道公钥轮换或 PKM.004 系统密钥轮换广播",
  },
  {
    id: "ccm-launcher",
    category: "security",
    name: "CCM 发射员",
    iconKey: "antenna",
    accent: "#db2777",
    description: "成功发送一条 CCM 公共控制报文。",
    hint: "在“仿真控制 → 公共控制”发起任意一条 CCM 公共控制报文",
  },
  {
    id: "ccm-collector",
    category: "security",
    name: "CCM 全家桶",
    iconKey: "broadcast",
    accent: "#be185d",
    radiantGold: true,
    description: "集齐全部 5 类公共控制主动发送报文（CCM.001/002/007/013/014）。",
    hint: "在“仿真控制 → 公共控制”累计发送齐 CCM.001、002、007、013、014",
    progress: {
      mode: "steps",
      target: 5,
      maxTarget: 5,
      unit: "类报文",
      stepLabels: {
        CCM001: "CCM.001",
        CCM002: "CCM.002",
        CCM007: "CCM.007",
        CCM013: "CCM.013",
        CCM014: "CCM.014",
      },
    },
  },
  {
    id: "takeover-architect",
    category: "security",
    name: "承接架构师",
    iconKey: "merge",
    accent: "#4f46e5",
    description: "成功发起一次新原机构承接通知（MEM.004.002）。",
    hint: "在“业务办理 → 业务主体”发送一次 MEM.004.002 新原机构承接关系通知",
  },

  // ==================== 风控与合规 ====================
  {
    id: "trade-compliance",
    category: "compliance",
    name: "贸易合规官",
    iconKey: "clipboardCheck",
    accent: "#0d9488",
    description: "在开启贸易背景校验后，完成一笔 CIM.031 贸易信息核验。",
    hint: "在“配置与参考 → 参数配置”开启 BASIC/STRICT 贸易背景校验，并在“查询诊断 → 贸易信息”查看登记详情",
  },
  {
    id: "risk-guardian",
    category: "compliance",
    name: "风控守门人",
    iconKey: "lockShield",
    accent: "#b91c1c",
    description: "成功执行一次票据风控处置（冻结/解冻、撤票或撤销不得转让）。",
    hint: "在“业务办理 → 票据业务发起”成功发起冻结/解冻、撤票（NES.014）或不得转让撤销（NES.015）",
  },
  {
    id: "recourse-negotiator",
    category: "compliance",
    name: "追索清偿手",
    iconKey: "gavel",
    accent: "#c2410c",
    description: "成功发起一笔追索通知（NES.012）或追索同意清偿（NES.013）。",
    hint: "在“业务办理 → 票据业务发起”发起一次追索通知或追索同意清偿",
  },
  {
    id: "exception-hunter",
    category: "compliance",
    name: "异常猎手",
    iconKey: "bugShield",
    accent: "#dc2626",
    description: "成功补收一条协议异常报文。",
    hint: "在“查询诊断 → 异常处理”页补收重放并处理成功",
  },

  // ==================== 联调与运维 ====================
  {
    id: "day-end-commander",
    category: "ops",
    name: "日终指挥官",
    iconKey: "moon",
    accent: "#4f46e5",
    description: "完成一次全部任务成功的日终批处理。",
    hint: "在“日终与对账 → 日终批处理”执行日终且无失败明细",
  },
  {
    id: "recon-master",
    category: "ops",
    name: "平账高手",
    iconKey: "scale",
    accent: "#059669",
    description: "让一次外部文件对账达到平账（BALANCED）。",
    hint: "在“日终与对账 → 文件与对账”导入或重跑对账直到平账",
  },
  {
    id: "message-collector",
    category: "ops",
    name: "报文高手",
    masterName: "报文大师",
    iconKey: "mail",
    masterIconKey: "crown",
    accent: "#0284c7",
    masterAccent: "#d97706",
    description: "累计查询报文达到 1,000 条。",
    masterDescription: "累计查询报文突破 10,000 条，进阶为报文大师。",
    hint: "系统报文查询表总数达到 1,000 条；继续积累到 10,000 条可进阶",
    progress: {
      mode: "count",
      target: 1000,
      masterTarget: 10000,
    },
  },
  {
    id: "time-traveler",
    category: "ops",
    name: "时光旅行者",
    iconKey: "hourglass",
    accent: "#9333ea",
    description: "手工调整过一次票交所业务日期或营业状态。",
    hint: "点击顶栏业务日期徽标并实际调整业务日期或阶段状态",
  },
  {
    id: "file-detective",
    category: "ops",
    name: "文件侦探",
    iconKey: "fileSearch",
    accent: "#0369a1",
    description: "在文件详情抽屉里查看了日终文件正文。",
    hint: "在“日终与对账 → 文件与对账”打开任意文件详情预览正文",
  },
  {
    id: "quick-search-geek",
    category: "ops",
    name: "速查极客",
    iconKey: "searchBolt",
    accent: "#2563eb",
    description: "使用全局速查（Ctrl/⌘+K）快速定位并跳转目标功能。",
    hint: "按 Ctrl/⌘+K 或点击顶栏搜索框，选中任意结果跳转定位",
  },
  {
    id: "flow-scholar",
    category: "ops",
    name: "图谱学者",
    iconKey: "bookFlow",
    accent: "#0e7490",
    description: "在业务流程展示页同时探索了「业务流程图谱」与「通知场景 AR/NT」。",
    hint: "在“配置与参考 → 业务流程展示”同时浏览流程图谱与 AR/NT 通知场景",
    progress: {
      mode: "steps",
      target: 2,
      maxTarget: 2,
      unit: "个视图",
      stepLabels: {
        atlas: "业务流程图谱",
        notifications: "通知场景 AR/NT",
      },
    },
  },

  // ==================== 隐藏彩蛋 ====================
  {
    id: "night-owl",
    category: "hidden",
    name: "夜航员",
    iconKey: "nightCity",
    accent: "#475569",
    hidden: true,
    description: "在 23:00—05:00 之间点亮模拟器，致敬深夜坚守联调的你。",
    hint: "深夜时段使用模拟器",
  },
  {
    id: "early-bird",
    category: "hidden",
    name: "早鸟联调员",
    iconKey: "sunrise",
    accent: "#ea580c",
    hidden: true,
    description: "在工作日 06:00—09:00 之间抢先发起业务或启动联调。",
    hint: "工作日清晨抢先开展联调",
  },
  {
    id: "date-cross-witness",
    category: "hidden",
    name: "跨日见证者",
    iconKey: "calendarArrow",
    accent: "#7c3aed",
    hidden: true,
    description: "完成业务日期推进后，在崭新的营业日立即成功签发出一张电票。",
    hint: "推进业务日期后在新营业日发起出票",
  },
];

export const ACHIEVEMENT_TOTAL = ACHIEVEMENT_BADGES.length;
