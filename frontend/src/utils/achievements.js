import { ACHIEVEMENT_BADGES } from "../constants/achievements";

const STORAGE_KEY = "bill-sim-achievements-v1";
const CONTEXT_STORAGE_KEY = "bill-sim-achievement-contexts-v1";
const PROGRESS_STORAGE_KEY = "bill-sim-achievement-progress-v1";
const TIER_NOTIFIED_STORAGE_KEY = "bill-sim-achievement-tiers-v1";
const DATE_CROSS_FLAG_KEY = "bill-sim-date-cross-pending-v1";

const CHANGED_EVENT = "achievements:changed";
const UNLOCKED_EVENT = "achievement:unlocked";
const MESSAGE_ACHIEVEMENT_ID = "message-collector";
const MESSAGE_ACHIEVEMENT_MIN = 1000;
const SYNC_URL = "/api/achievements/sync";
const RESET_URL = "/api/achievements/reset";
const LEADERBOARD_URL = "/api/achievements/leaderboard";

function safeReadJson(key, fallback) {
  if (typeof window === "undefined") return fallback;
  try {
    const raw = window.localStorage.getItem(key);
    if (!raw) return fallback;
    const parsed = JSON.parse(raw);
    return parsed && typeof parsed === "object" ? parsed : fallback;
  } catch (error) {
    return fallback;
  }
}

function safeWriteJson(key, value) {
  if (typeof window === "undefined") return;
  try {
    window.localStorage.setItem(key, JSON.stringify(value));
  } catch (error) {
    // 隐私模式或存储配额不足时保留内存态，不中断主流程。
  }
}

function mergeBadges(local, server) {
  const merged = { ...local };
  for (const [id, unlockedAt] of Object.entries(server ?? {})) {
    if (!merged[id] || new Date(unlockedAt) < new Date(merged[id])) {
      merged[id] = unlockedAt;
    }
  }
  return merged;
}

function mergeContexts(local, server) {
  const merged = { ...local };
  for (const [id, text] of Object.entries(server ?? {})) {
    if (typeof text === "string" && text.trim() && !merged[id]) {
      merged[id] = text.trim();
    }
  }
  return merged;
}

function mergeProgress(local, server) {
  const merged = {};
  const allKeys = new Set([
    ...Object.keys(local ?? {}),
    ...Object.keys(server ?? {}),
  ]);
  for (const key of allKeys) {
    const set = new Set();
    for (const item of local?.[key] ?? []) {
      if (typeof item === "string" && item.trim()) set.add(item.trim());
    }
    for (const item of server?.[key] ?? []) {
      if (typeof item === "string" && item.trim()) set.add(item.trim());
    }
    if (set.size > 0) {
      merged[key] = Array.from(set).sort();
    }
  }
  return merged;
}

function notifyChanged() {
  if (typeof window === "undefined") return;
  window.dispatchEvent(new Event(CHANGED_EVENT));
}

function readNotifiedTiers() {
  return safeReadJson(TIER_NOTIFIED_STORAGE_KEY, {});
}

function markTierNotified(id, tier) {
  const current = readNotifiedTiers();
  if ((current[id] ?? 0) >= tier) return false;
  safeWriteJson(TIER_NOTIFIED_STORAGE_KEY, { ...current, [id]: tier });
  return true;
}

async function readSyncResponse(response) {
  if (!response.ok) return null;
  const body = await response.json();
  return body && typeof body === "object" ? body : null;
}

function applyServerBody(body) {
  const mergedBadges = mergeBadges(readAchievements(), body.badges);
  const mergedContexts = mergeContexts(readAchievementContexts(), body.contexts);
  const mergedProgress = mergeProgress(readAchievementProgress(), body.progress);
  safeWriteJson(STORAGE_KEY, mergedBadges);
  safeWriteJson(CONTEXT_STORAGE_KEY, mergedContexts);
  safeWriteJson(PROGRESS_STORAGE_KEY, mergedProgress);
  notifyChanged();
  return {
    achievements: mergedBadges,
    contexts: mergedContexts,
    progress: mergedProgress,
    clientIp: typeof body.clientIp === "string" ? body.clientIp : "",
  };
}

/**
 * 合并本地和服务端成就、解锁上下文及多步进度，并返回当前工位 IP。
 */
export async function syncAchievementsWithServer() {
  const localBadges = readAchievements();
  const localContexts = readAchievementContexts();
  const localProgress = readAchievementProgress();
  try {
    const response = await fetch(SYNC_URL, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        badges: localBadges,
        contexts: localContexts,
        progress: localProgress,
      }),
    });
    const body = await readSyncResponse(response);
    if (!body) return null;
    return applyServerBody(body);
  } catch (error) {
    return null;
  }
}

function pushDeltaToServer({ badges = {}, contexts = {}, progress = {} }) {
  if (typeof window === "undefined") return;
  fetch(SYNC_URL, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ badges, contexts, progress }),
  })
    .then(readSyncResponse)
    .then((body) => {
      if (!body) return;
      applyServerBody(body);
    })
    .catch(() => {
      // 服务端暂不可用时保留本地缓存，下次同步时合并。
    });
}

/**
 * 读取本机已解锁徽章映射（badgeId -> unlockedAt）。
 */
export function readAchievements() {
  const parsed = safeReadJson(STORAGE_KEY, {});
  const known = new Set(ACHIEVEMENT_BADGES.map((badge) => badge.id));
  const result = {};
  for (const [id, unlockedAt] of Object.entries(parsed)) {
    if (known.has(id) && typeof unlockedAt === "string" && unlockedAt) {
      result[id] = unlockedAt;
    }
  }
  return result;
}

/**
 * 读取本机已解锁徽章上下文映射（badgeId -> context text）。
 */
export function readAchievementContexts() {
  const parsed = safeReadJson(CONTEXT_STORAGE_KEY, {});
  const known = new Set(ACHIEVEMENT_BADGES.map((badge) => badge.id));
  const result = {};
  for (const [id, text] of Object.entries(parsed)) {
    if (known.has(id) && typeof text === "string" && text.trim()) {
      result[id] = text.trim();
    }
  }
  return result;
}

/**
 * 读取本机多步进度映射（badgeId -> string[]）。
 */
export function readAchievementProgress() {
  const parsed = safeReadJson(PROGRESS_STORAGE_KEY, {});
  const known = new Set(ACHIEVEMENT_BADGES.map((badge) => badge.id));
  const result = {};
  for (const [id, items] of Object.entries(parsed)) {
    if (known.has(id) && Array.isArray(items)) {
      const cleaned = Array.from(
        new Set(
          items
            .filter((item) => typeof item === "string" && item.trim())
            .map((item) => item.trim()),
        ),
      ).sort();
      if (cleaned.length > 0) result[id] = cleaned;
    }
  }
  return result;
}

function dispatchToast(badge, unlockedAt, presentation = null, isTierUp = false) {
  if (typeof window === "undefined") return;
  window.dispatchEvent(
    new CustomEvent(UNLOCKED_EVENT, {
      detail: { badge, unlockedAt, presentation, isTierUp },
    }),
  );
}

/**
 * 解锁一个成就徽章并广播事件；支持携带轻量解锁上下文说明。
 *
 * @param {string} id 徽章 ID
 * @param {object|null} optionsOrPresentation 可传入 `{ context, presentation }` 或兼容旧版 `{ name, iconKey, accent }`
 */
export function unlockAchievement(id, optionsOrPresentation = null) {
  const badge = ACHIEVEMENT_BADGES.find((item) => item.id === id);
  if (!badge || typeof window === "undefined") return false;

  const isOptionBag =
    optionsOrPresentation &&
    ("context" in optionsOrPresentation || "presentation" in optionsOrPresentation);
  const context = isOptionBag
    ? typeof optionsOrPresentation.context === "string"
      ? optionsOrPresentation.context.trim()
      : ""
    : "";
  const presentation = isOptionBag
    ? optionsOrPresentation.presentation ?? null
    : optionsOrPresentation;

  const current = readAchievements();
  const currentContexts = readAchievementContexts();
  if (current[id]) {
    if (context && !currentContexts[id]) {
      const nextContexts = { ...currentContexts, [id]: context };
      safeWriteJson(CONTEXT_STORAGE_KEY, nextContexts);
      notifyChanged();
      pushDeltaToServer({
        badges: { [id]: current[id] },
        contexts: { [id]: context },
      });
    }
    return false;
  }

  const unlockedAt = new Date().toISOString();
  const next = { ...current, [id]: unlockedAt };
  safeWriteJson(STORAGE_KEY, next);
  if (context) {
    safeWriteJson(CONTEXT_STORAGE_KEY, { ...currentContexts, [id]: context });
  }
  markTierNotified(id, 1);
  dispatchToast(badge, unlockedAt, presentation, false);
  notifyChanged();
  pushDeltaToServer({
    badges: { [id]: unlockedAt },
    contexts: context ? { [id]: context } : {},
  });
  return true;
}

/**
 * 记录进度型徽章的某个已完成子步骤（去重并持久化到服务端），并在达到门槛或更高阶位时自动解锁/进阶弹窗。
 */
export function recordAchievementStep(badgeId, stepKey, contextText = "") {
  const badge = ACHIEVEMENT_BADGES.find((item) => item.id === badgeId);
  if (!badge || !badge.progress || badge.progress.mode !== "steps") return false;
  if (typeof window === "undefined") return false;
  const normalizedStep = String(stepKey ?? "").trim();
  if (!normalizedStep) return false;

  const allProgress = readAchievementProgress();
  const existingSteps = allProgress[badgeId] ?? [];
  const hasStep = existingSteps.includes(normalizedStep);
  const nextSteps = hasStep
    ? existingSteps
    : Array.from(new Set([...existingSteps, normalizedStep])).sort();

  if (!hasStep) {
    safeWriteJson(PROGRESS_STORAGE_KEY, {
      ...allProgress,
      [badgeId]: nextSteps,
    });
    notifyChanged();
  }

  const count = nextSteps.length;
  const target = badge.progress.target ?? 1;
  const tiers = badge.progress.tiers ?? null;
  const currentBadges = readAchievements();
  let newlyUnlocked = false;

  if (count >= target) {
    if (tiers && tiers.length > 0) {
      let activeTier = tiers[0];
      for (const t of tiers) {
        if (count >= t.min) activeTier = t;
      }
      if (!currentBadges[badgeId]) {
        newlyUnlocked = unlockAchievement(badgeId, {
          context:
            contextText ||
            `累计完成 ${count} ${badge.progress.unit ?? "项"}`,
          presentation: {
            name: activeTier.name,
            accent: activeTier.accent,
            tierLabel: activeTier.label,
          },
        });
        markTierNotified(badgeId, activeTier.tier);
      } else if (activeTier.tier > 1 && markTierNotified(badgeId, activeTier.tier)) {
        dispatchToast(
          badge,
          new Date().toISOString(),
          {
            name: activeTier.name,
            accent: activeTier.accent,
            tierLabel: activeTier.label,
          },
          true,
        );
      }
    } else if (!currentBadges[badgeId]) {
      newlyUnlocked = unlockAchievement(badgeId, {
        context:
          contextText ||
          `全部完成 ${count}/${target} ${badge.progress.unit ?? "项"}`,
      });
    }
  }

  if (!hasStep && !newlyUnlocked) {
    pushDeltaToServer({ progress: { [badgeId]: nextSteps } });
  } else if (!hasStep && newlyUnlocked) {
    pushDeltaToServer({ progress: { [badgeId]: nextSteps } });
  }
  return !hasStep;
}

/**
 * 按报文查询表总数同步“报文高手 / 报文大师”成就，并在 1,000 → 10,000 突破时触发进阶 Toast。
 */
export function syncMessageAchievement(total) {
  const numeric = Number(total);
  if (!Number.isFinite(numeric) || numeric < MESSAGE_ACHIEVEMENT_MIN) return;
  const badge = ACHIEVEMENT_BADGES.find(
    (item) => item.id === MESSAGE_ACHIEVEMENT_ID,
  );
  if (!badge) return;
  const reachedMaster = numeric >= badge.progress.masterTarget;
  const current = readAchievements();
  const formattedCount = numeric.toLocaleString("zh-CN");

  if (!current[MESSAGE_ACHIEVEMENT_ID]) {
    const presentation = reachedMaster
      ? {
          name: badge.masterName,
          iconKey: badge.masterIconKey,
          accent: badge.masterAccent,
          tierLabel: "大师",
        }
      : null;
    unlockAchievement(MESSAGE_ACHIEVEMENT_ID, {
      context: `报文查询总量达到 ${formattedCount} 条`,
      presentation,
    });
    if (reachedMaster) {
      markTierNotified(MESSAGE_ACHIEVEMENT_ID, 2);
    }
    return;
  }

  if (reachedMaster && markTierNotified(MESSAGE_ACHIEVEMENT_ID, 2)) {
    dispatchToast(
      badge,
      new Date().toISOString(),
      {
        name: badge.masterName,
        iconKey: badge.masterIconKey,
        accent: badge.masterAccent,
        tierLabel: "大师",
      },
      true,
    );
  }
}

/**
 * 标记本次会话已推进票交所业务日期，随后在新营业日发起出票时点亮隐藏成就「跨日见证者」。
 */
export function markBusinessDateAdvanced(toDate) {
  if (typeof window === "undefined" || !toDate) return;
  try {
    window.localStorage.setItem(DATE_CROSS_FLAG_KEY, String(toDate).slice(0, 10));
  } catch (error) {
    // 忽略存储不可用
  }
}

export function checkDateCrossWitnessOnIssue(currentBusinessDate) {
  if (typeof window === "undefined") return;
  try {
    const markedDate = window.localStorage.getItem(DATE_CROSS_FLAG_KEY);
    if (!markedDate) return;
    if (!currentBusinessDate || String(currentBusinessDate).slice(0, 10) >= markedDate) {
      unlockAchievement("date-cross-witness", {
        context: `切日至 ${currentBusinessDate || markedDate} 后完成首笔出票`,
      });
      window.localStorage.removeItem(DATE_CROSS_FLAG_KEY);
    }
  } catch (error) {
    // 忽略
  }
}

/**
 * 检查隐藏成就「早鸟联调员」（工作日 06:00–09:00 之间发起业务或登录）。
 */
export function checkEarlyBirdAchievement(contextText = "") {
  const now = new Date();
  const day = now.getDay();
  const hour = now.getHours();
  if (day >= 1 && day <= 5 && hour >= 6 && hour < 9) {
    const timeText = now.toLocaleTimeString("zh-CN", {
      hour: "2-digit",
      minute: "2-digit",
      hour12: false,
    });
    unlockAchievement("early-bird", {
      context: contextText
        ? `${timeText} · ${contextText}`
        : `工作日 ${timeText} 抢先开展联调`,
    });
  }
}

/**
 * 获取工位成就 Top 5 排行榜及当前工位排名（按点亮卡片数降序、更早达成靠前）。
 */
export async function fetchAchievementLeaderboard() {
  try {
    const response = await fetch(LEADERBOARD_URL);
    if (!response.ok) return null;
    const body = await response.json();
    if (!body || typeof body !== "object") return null;
    return {
      clientIp: typeof body.clientIp === "string" ? body.clientIp : "",
      totalRanked: Number(body.totalRanked ?? 0),
      inTop: Boolean(body.inTop),
      top: Array.isArray(body.top) ? body.top : [],
      myRank: body.myRank && typeof body.myRank === "object" ? body.myRank : null,
    };
  } catch (error) {
    return null;
  }
}

/**
 * 清空本机和服务端当前工位的全部成就、上下文、进度与阶位通知记录。
 * 等待服务端返回以准确反馈同步结果，避免静默失败造成“清空后又复活”的困惑。
 *
 * @returns {Promise<{ serverCleared: boolean }>}
 */
export async function resetAchievements() {
  if (typeof window === "undefined") return { serverCleared: false };
  try {
    window.localStorage.removeItem(STORAGE_KEY);
    window.localStorage.removeItem(CONTEXT_STORAGE_KEY);
    window.localStorage.removeItem(PROGRESS_STORAGE_KEY);
    window.localStorage.removeItem(TIER_NOTIFIED_STORAGE_KEY);
    window.localStorage.removeItem(DATE_CROSS_FLAG_KEY);
  } catch (error) {
    // 存储不可用时仍尝试清空服务端。
  }
  notifyChanged();
  try {
    const response = await fetch(RESET_URL, { method: "POST" });
    return { serverCleared: response.ok };
  } catch (error) {
    return { serverCleared: false };
  }
}
