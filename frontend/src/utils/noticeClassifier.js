/**
 * 方案 C（轻重分层双轨）全局通知语义推导器：
 * - 自动识别四色金融语义（success / info / warn / error），100% 兼容全站既有 showNotice(msg) 调用；
 * - 轻操作反馈（短单行 success/info）自动归为紧凑毛玻璃胶囊（pill）；
 * - 警告/报错、长回执或含 30 位票据包号/33 位报文号/9 位 CPES 处理码的消息自动升格为结构化通知卡（card），
 *   附带语义标题行与一键复制能力。
 */

export const NOTICE_TONES = Object.freeze({
  SUCCESS: "success",
  INFO: "info",
  WARN: "warn",
  ERROR: "error",
});

export const NOTICE_VARIANTS = Object.freeze({
  PILL: "pill",
  CARD: "card",
});

const ERROR_PATTERN =
  /失败|错误|异常|拒绝|无法|不能|无效|未配置|超时|冲突|阻断|驳回|不允许|不存在|不合法|HTTP\s*[45]\d\d|\b[RCEMUFZB][012][OS][0-9][A-Z0-9]{5}\b/i;

const EXPLICIT_SUCCESS_COMPLETION_PATTERN =
  /已保存|已设置|已开启|已关闭|已启用|已禁用|已停用|已创建|已更新|已删除|已提交|已发送|已复制|已恢复|已切换|已绑定|已登录|已退出|已清空|已重置|已生成|已触发|已撤销|已取消|已解除|已确认|已重发|已改派|已改期|已认领|已释放|已导入|已导出|已清零|已清理|已生效|已紧急熔断|已完成|已受理|已请求取消|已重新进入|通过|成功/;

const WARN_PATTERN =
  /警告|告警|提醒|注意|受限|强制退出|未登录|未绑定|风险|降级|尚未加载|未找到|暂停/;

const SUCCESS_PATTERN =
  /成功|已完成|已受理|已保存|已设置|已开启|已关闭|已启用|已禁用|已停用|已创建|已更新|已删除|已提交|已发送|已复制|已恢复|已切换|已绑定|已登录|已退出|已清空|已重置|已生成|已触发|已撤销|已取消|已解除|已确认|已重发|已改派|已改期|已认领|已释放|已导入|已导出|已清零|已清理|已生效|已紧急熔断|已请求取消|已重新进入|通过|完成/;

const CPES_CODE_PATTERN = /\b([RCEMUFZB][012][IWOS][0-9][A-Z0-9]{5})\b/;
const LONG_IDENTIFIER_PATTERN = /\b\d{20,35}\b/;
const PILL_MAX_LENGTH = 44;

const DEFAULT_TITLES = Object.freeze({
  [NOTICE_TONES.SUCCESS]: "操作完成",
  [NOTICE_TONES.INFO]: "系统通知",
  [NOTICE_TONES.WARN]: "状态提醒",
  [NOTICE_TONES.ERROR]: "操作失败",
});

export function normalizeNoticeTone(rawTone, message = "") {
  const explicit = String(rawTone ?? "").trim().toLowerCase();
  if (
    explicit === NOTICE_TONES.SUCCESS ||
    explicit === NOTICE_TONES.INFO ||
    explicit === NOTICE_TONES.WARN ||
    explicit === NOTICE_TONES.ERROR
  ) {
    return explicit;
  }
  const text = String(message ?? "").trim();
  if (ERROR_PATTERN.test(text)) return NOTICE_TONES.ERROR;
  if (EXPLICIT_SUCCESS_COMPLETION_PATTERN.test(text) && !/强制退出|受限|未登录|未绑定|风险|降级/.test(text)) {
    return NOTICE_TONES.SUCCESS;
  }
  if (WARN_PATTERN.test(text)) return NOTICE_TONES.WARN;
  if (SUCCESS_PATTERN.test(text)) return NOTICE_TONES.SUCCESS;
  return NOTICE_TONES.INFO;
}

export function extractCpesCodeFromMessage(message = "") {
  const match = String(message ?? "").match(CPES_CODE_PATTERN);
  return match ? match[1] : "";
}

export function inferNoticeMeta(rawMessage, options = {}) {
  const message = String(rawMessage ?? "").trim();
  const tone = normalizeNoticeTone(options?.tone, message);
  const explicitVariant = String(options?.variant ?? "").trim().toLowerCase();
  const explicitTitle = String(options?.title ?? "").trim();

  let variant;
  if (explicitVariant === NOTICE_VARIANTS.PILL || explicitVariant === NOTICE_VARIANTS.CARD) {
    variant = explicitVariant;
  } else {
    const isImportantTone = tone === NOTICE_TONES.ERROR || tone === NOTICE_TONES.WARN;
    const isRichContent =
      Boolean(explicitTitle) ||
      message.length > PILL_MAX_LENGTH ||
      message.includes("\n") ||
      CPES_CODE_PATTERN.test(message) ||
      LONG_IDENTIFIER_PATTERN.test(message);
    variant = isImportantTone || isRichContent ? NOTICE_VARIANTS.CARD : NOTICE_VARIANTS.PILL;
  }

  let title = explicitTitle;
  if (!title && variant === NOTICE_VARIANTS.CARD) {
    const baseTitle = DEFAULT_TITLES[tone] ?? DEFAULT_TITLES[NOTICE_TONES.INFO];
    const cpesCode = extractCpesCodeFromMessage(message);
    title = cpesCode ? `${baseTitle} · ${cpesCode}` : baseTitle;
  }

  let durationMs;
  if (options?.sticky === true) {
    durationMs = 0;
  } else if (Number.isFinite(Number(options?.durationMs)) && Number(options.durationMs) >= 0) {
    durationMs = Number(options.durationMs);
  } else if (variant === NOTICE_VARIANTS.PILL) {
    durationMs = tone === NOTICE_TONES.SUCCESS ? 3200 : 3800;
  } else if (tone === NOTICE_TONES.ERROR) {
    durationMs = 8500;
  } else if (tone === NOTICE_TONES.WARN) {
    durationMs = 5600;
  } else {
    durationMs = 4600;
  }

  return {
    message,
    tone,
    variant,
    title,
    durationMs,
  };
}

function noticeRetentionPriority(item) {
  if (!item) return 0;
  if (item.durationMs === 0) return 5; // sticky
  if (item.tone === NOTICE_TONES.ERROR) return 4;
  if (item.tone === NOTICE_TONES.WARN) return 3;
  if (item.variant === NOTICE_VARIANTS.CARD) return 2;
  return 1;
}

/**
 * 通知队列入队与优先级保护裁剪：
 * - 同文案同语义同作用域去重并顶置刷新倒计时；
 * - 超出上限（默认 3 条）时优先淘汰最旧的最低优先级项（轻胶囊优先让位给报错/常驻/告警卡片），
 *   避免连续轻操作无声挤掉用户尚未阅读的报错或常驻提醒。
 */
export function enqueueNotice(prevList, nextItem, maxVisible = 3) {
  const list = Array.isArray(prevList) ? prevList : [];
  const existingIndex = list.findIndex(
    (item) =>
      item.message === nextItem.message &&
      item.tone === nextItem.tone &&
      item.pageId === nextItem.pageId,
  );
  let merged;
  if (existingIndex >= 0) {
    const refreshed = {
      ...list[existingIndex],
      ...nextItem,
      id: list[existingIndex].id,
      createdAt: list[existingIndex].createdAt,
      updatedAt: nextItem.updatedAt,
    };
    merged = [refreshed, ...list.filter((_, idx) => idx !== existingIndex)];
  } else {
    merged = [nextItem, ...list];
  }
  if (merged.length <= maxVisible) {
    return merged;
  }
  const result = [...merged];
  while (result.length > maxVisible) {
    // 索引 0 为刚进入的新通知，始终保留；从尾部（最旧）起找最低优先级项淘汰
    let evictIdx = result.length - 1;
    let lowestPriority = noticeRetentionPriority(result[evictIdx]);
    for (let i = result.length - 2; i >= 1; i -= 1) {
      const p = noticeRetentionPriority(result[i]);
      if (p < lowestPriority) {
        lowestPriority = p;
        evictIdx = i;
      }
    }
    result.splice(evictIdx, 1);
  }
  return result;
}
