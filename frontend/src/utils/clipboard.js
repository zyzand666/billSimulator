/**
 * 兼容内网 HTTP（非安全上下文）与 HTTPS 环境的统一剪贴板复制工具。
 *
 * <p>优先使用现代 Clipboard API；在 `http://10.x.x.x` 等非安全上下文或权限受限时
 * 自动降级到临时 `<textarea>` + `document.execCommand("copy")`，避免静默报错。
 *
 * @param {string|null|undefined} text 待复制文本。
 * @returns {Promise<boolean>} 复制是否成功。
 */
export async function copyTextSafe(text) {
  const value = text === null || text === undefined ? "" : String(text);
  if (!value) return false;
  if (typeof navigator !== "undefined" && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(value);
      return true;
    } catch {
      // 内网 HTTP 或失焦状态下 Clipboard API 会抛出 SecurityError，降级继续尝试。
    }
  }
  if (typeof document === "undefined") return false;
  try {
    const textarea = document.createElement("textarea");
    textarea.value = value;
    textarea.setAttribute("readonly", "");
    textarea.style.position = "fixed";
    textarea.style.top = "-9999px";
    textarea.style.left = "-9999px";
    document.body.appendChild(textarea);
    textarea.focus();
    textarea.select();
    const ok = document.execCommand("copy");
    document.body.removeChild(textarea);
    return Boolean(ok);
  } catch {
    return false;
  }
}
