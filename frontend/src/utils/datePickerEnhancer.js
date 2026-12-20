const PICKER_INPUT_TYPES = new Set([
  "date",
  "datetime-local",
  "month",
  "week",
  "time",
]);

const INDICATOR_HIT_WIDTH_PX = 28;

/**
 * 全局增强原生日期/时间输入框：点击年月日或时间文本区域时直接弹出原生选择器，
 * 无需精准点击右侧小日历/时钟图标；点击图标区域仍交由浏览器原生切换开关，
 * 同时保留键盘直接输入能力。
 *
 * @returns {() => void} 卸载监听器的清理函数。
 */
export function installDatePickerEnhancer() {
  if (typeof document === "undefined") {
    return () => {};
  }

  const handleClick = (event) => {
    if (event.defaultPrevented || event.button !== 0 || !event.isTrusted) {
      return;
    }
    const target = event.target;
    if (
      !(target instanceof HTMLInputElement) ||
      !PICKER_INPUT_TYPES.has(target.type) ||
      target.disabled ||
      target.readOnly ||
      typeof target.showPicker !== "function"
    ) {
      return;
    }

    const rect = target.getBoundingClientRect();
    const isLabelForwardedClick = event.clientX === 0 && event.clientY === 0;
    if (
      !isLabelForwardedClick &&
      rect.width > 0 &&
      rect.right - event.clientX <= INDICATOR_HIT_WIDTH_PX
    ) {
      return;
    }

    try {
      target.showPicker();
    } catch {
      // 浏览器拒绝或当前上下文不支持 showPicker 时静默回退到原生行为
    }
  };

  // 使用捕获阶段监听，确保在阻止冒泡的弹窗与侧边抽屉内同样生效
  document.addEventListener("click", handleClick, true);
  return () => {
    document.removeEventListener("click", handleClick, true);
  };
}
