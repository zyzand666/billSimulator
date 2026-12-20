/**
 * 场景造票工厂（三方案融合版）快捷配方、自由组合步骤定义与格式化工具。
 */

export const SAVED_RECIPES_STORAGE_KEY = "cpes-sf-saved-recipes-v1";

export const QUANTITY_QUICK_PICKS = [1, 2, 3, 5, 10];
export const AMOUNT_QUICK_PICKS = [100000, 200000, 500000, 1000000, 5000000];
export const TENOR_QUICK_PICKS = [30, 60, 90, 120, 180];
export const HOPS_QUICK_PICKS = [1, 2, 3, 4, 5];

export const STEP_PALETTE = [
  {
    stepType: "ENDORSE",
    title: "连续背书转让",
    sub: "NES.006 · 1~5 手构建责任链",
    tone: "teal",
    defaults: () => ({ stepType: "ENDORSE", hops: 2 }),
  },
  {
    stepType: "SPLIT",
    title: "多次拆包交易",
    sub: "1~20 笔 · 背书/质押/贴现/混合",
    tone: "teal",
    defaults: () => ({
      stepType: "SPLIT",
      splitCount: 3,
      splitBusinessType: "MIXED",
      splitMode: "REMAINDER_CHAIN",
      customSplitAmountsText: "",
    }),
  },
  {
    stepType: "BACK_ENDORSE",
    title: "回头票闭环",
    sub: "出票人/前手/承兑人/多次循环",
    tone: "crimson",
    defaults: () => ({
      stepType: "BACK_ENDORSE",
      backEndorseType: "DRAWER_RETURN",
      hops: 2,
    }),
  },
  {
    stepType: "PLEDGE",
    title: "质押签收",
    sub: "NES.009 · 已质押待解押",
    tone: "blue",
    defaults: () => ({ stepType: "PLEDGE" }),
  },
  {
    stepType: "DISCOUNT_BUYOUT",
    title: "买断式贴现",
    sub: "NES.007 BC08 · 可选转贴现合规",
    tone: "blue",
    defaults: () => ({
      stepType: "DISCOUNT_BUYOUT",
      discountRate: "0.024",
      settlementMode: "ST02",
      tradeReady: false,
    }),
  },
  {
    stepType: "DISCOUNT_REPO",
    title: "回购式贴现",
    sub: "BC09 + 自动打开回购赎回窗口",
    tone: "blue",
    defaults: () => ({
      stepType: "DISCOUNT_REPO",
      discountRate: "0.024",
      settlementMode: "ST02",
      openRepoWindow: true,
    }),
  },
  {
    stepType: "TIME_WARP",
    title: "单票时空机调期",
    sub: "不动营业日 · T-1 / T=0 / 逾期",
    tone: "amber",
    defaults: () => ({
      stepType: "TIME_WARP",
      dueOffsetDays: 1,
      triggerPromptPayment: false,
    }),
  },
  {
    stepType: "DISHONOR",
    title: "到期拒付待追索",
    sub: "NES.011 SU01 · 激活追索地图",
    tone: "crimson",
    defaults: () => ({ stepType: "DISHONOR" }),
  },
];

/**
 * 覆盖原有 10 大经典场景的一行紧凑快捷配方胶囊，点击即刻填入自然语言造票句并允许继续自由增删组合。
 */
export const QUICK_RECIPES = [
  {
    key: "READY_SPLITTABLE_BILL",
    label: "标准可拆银票",
    dotColor: "#1e5aa8",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "100000.00",
      splitFlag: "1",
      tenorDays: "90",
      steps: [],
    },
  },
  {
    key: "SPLIT_MULTI_ENDORSE",
    label: "拆包 + 多手背书",
    dotColor: "#0f766e",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "500000.00",
      splitFlag: "1",
      tenorDays: "120",
      steps: [
        { stepType: "ENDORSE", hops: 2 },
        {
          stepType: "SPLIT",
          splitCount: 3,
          splitBusinessType: "ENDORSEMENT",
          splitMode: "REMAINDER_CHAIN",
          customSplitAmountsText: "",
        },
      ],
    },
  },
  {
    key: "BACK_ENDORSEMENT_LOOP",
    label: "回头票闭环",
    dotColor: "#b43432",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "200000.00",
      splitFlag: "1",
      tenorDays: "90",
      steps: [
        { stepType: "BACK_ENDORSE", backEndorseType: "DRAWER_RETURN", hops: 2 },
      ],
    },
  },
  {
    key: "CUSTOM_MULTI_SPLIT",
    label: "10 次混合拆包",
    dotColor: "#0f766e",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "1000000.00",
      splitFlag: "1",
      tenorDays: "120",
      steps: [
        {
          stepType: "SPLIT",
          splitCount: 10,
          splitBusinessType: "MIXED",
          splitMode: "REMAINDER_CHAIN",
          customSplitAmountsText: "",
        },
      ],
    },
  },
  {
    key: "PLEDGED_ACTIVE",
    label: "已质押待解押",
    dotColor: "#2563eb",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "200000.00",
      splitFlag: "1",
      tenorDays: "90",
      steps: [{ stepType: "PLEDGE" }],
    },
  },
  {
    key: "DISCOUNT_BUYOUT_DONE",
    label: "买断式贴现",
    dotColor: "#2563eb",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "300000.00",
      splitFlag: "1",
      tenorDays: "120",
      steps: [
        {
          stepType: "DISCOUNT_BUYOUT",
          discountRate: "0.024",
          settlementMode: "ST02",
          tradeReady: false,
        },
      ],
    },
  },
  {
    key: "DISCOUNT_REPO_NEAR_DUE",
    label: "回购贴现临期",
    dotColor: "#2563eb",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "250000.00",
      splitFlag: "1",
      tenorDays: "120",
      steps: [
        {
          stepType: "DISCOUNT_REPO",
          discountRate: "0.024",
          settlementMode: "ST02",
          openRepoWindow: true,
        },
      ],
    },
  },
  {
    key: "DUE_TOMORROW_PROMPT",
    label: "明日到期 (T-1)",
    dotColor: "#b45309",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "150000.00",
      splitFlag: "1",
      tenorDays: "90",
      steps: [{ stepType: "TIME_WARP", dueOffsetDays: 1, triggerPromptPayment: false }],
    },
  },
  {
    key: "DISHONORED_FOR_RECOURSE",
    label: "拒付待追索",
    dotColor: "#b43432",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "180000.00",
      splitFlag: "1",
      tenorDays: "90",
      steps: [
        { stepType: "ENDORSE", hops: 2 },
        { stepType: "DISHONOR" },
      ],
    },
  },
  {
    key: "TRADE_READY_PACKAGE",
    label: "转贴现/再贴现合规",
    dotColor: "#6d28d9",
    recipe: {
      quantity: 1,
      billType: "AC01",
      amount: "1000000.00",
      splitFlag: "1",
      tenorDays: "120",
      steps: [
        {
          stepType: "DISCOUNT_BUYOUT",
          discountRate: "0.024",
          settlementMode: "ST02",
          tradeReady: true,
        },
      ],
    },
  },
];

export const BACK_SHORT_LABELS = {
  DRAWER_RETURN: "出票人回头",
  PRIOR_ENDORSER_RETURN: "前手回头",
  ACCEPTOR_RETURN: "承兑人回头(商票)",
  MULTI_LOOP: "多次循环回头",
};

export const SPLIT_BIZ_SHORT_LABELS = {
  MIXED: "混合轮转",
  ENDORSEMENT: "背书拆包",
  PLEDGE: "质押拆包",
  DISCOUNT: "贴现拆包",
};

export function formatAmountCompact(raw) {
  const n = Number(raw);
  if (!Number.isFinite(n) || n <= 0) return "0 元";
  if (n >= 10000 && n % 10000 === 0) {
    return `${(n / 10000).toLocaleString("zh-CN")} 万元`;
  }
  return `${n.toLocaleString("zh-CN", { minimumFractionDigits: 0, maximumFractionDigits: 2 })} 元`;
}

export function describeStepToken(step) {
  if (!step) return { label: "未知步骤", tone: "amber" };
  switch (step.stepType) {
    case "ENDORSE":
      return { label: `连续背书 ${step.hops || 2} 手`, tone: "teal" };
    case "SPLIT": {
      const biz = SPLIT_BIZ_SHORT_LABELS[step.splitBusinessType] || "混合轮转";
      const modeTag = step.splitMode === "CASCADE_CHILD" ? "·级联" : "";
      return {
        label: `拆包 ${step.splitCount || 3} 笔（${biz}${modeTag}）`,
        tone: "teal",
      };
    }
    case "BACK_ENDORSE":
      return {
        label: `↺ ${BACK_SHORT_LABELS[step.backEndorseType] || "出票人回头"}`,
        tone: "crimson",
      };
    case "PLEDGE":
      return { label: "质押签收 (NES.009)", tone: "blue" };
    case "DISCOUNT_BUYOUT": {
      const pct = Number.isFinite(Number(step.discountRate))
        ? `${(Number(step.discountRate) * 100).toFixed(2)}%`
        : "2.40%";
      return {
        label: `${step.tradeReady ? "转贴现合规买断贴现" : "买断式贴现"} (${pct})`,
        tone: "blue",
      };
    }
    case "DISCOUNT_REPO":
      return {
        label: step.openRepoWindow === false ? "回购式贴现 (BC09)" : "回购贴现 + 打开赎回窗口",
        tone: "blue",
      };
    case "TIME_WARP": {
      const d = Number(step.dueOffsetDays ?? 1);
      if (d === 1) return { label: "调期至明日到期 (T-1)", tone: "amber" };
      if (d === 0) {
        return {
          label: step.triggerPromptPayment ? "今日到期并提示付款" : "调期至今日到期 (T=0)",
          tone: "amber",
        };
      }
      if (d < 0) return { label: `调期至已逾期 ${Math.abs(d)} 天`, tone: "amber" };
      return { label: `调期至 ${d} 天后到期`, tone: "amber" };
    }
    case "DISHONOR":
      return { label: "到期拒付待追索 (SU01)", tone: "crimson" };
    default:
      return { label: step.stepType, tone: "amber" };
  }
}

export function loadSavedRecipes() {
  try {
    const raw = window.localStorage.getItem(SAVED_RECIPES_STORAGE_KEY);
    if (!raw) return [];
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : [];
  } catch {
    return [];
  }
}

export function persistSavedRecipes(list) {
  try {
    window.localStorage.setItem(SAVED_RECIPES_STORAGE_KEY, JSON.stringify(list));
  } catch {
    // ignore storage quota errors
  }
}
