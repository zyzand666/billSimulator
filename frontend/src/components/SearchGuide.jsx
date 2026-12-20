import { useEffect, useRef, useState } from "react";

/**
 * 搜索引导层。
 *
 * 跳转后把目标控件滚动到视口并加临时高亮环，同时显示一张“点哪里”的说明卡片：
 * - 顶栏内的控件（业务日期、执行日终等）：卡片放在控件左侧同一行，避免挡住搜索框；
 * - 普通控件：卡片优先放在目标上方，放不下时放下方；
 * - 大面积面板/长列表：卡片固定在视口右上角，避免压住页面底部内容。
 * 目标元素可能因页面重新渲染被替换，这里会持续补回高亮类并重新定位。
 * 只在页面上做视觉引导，不点击、不提交任何业务操作。
 */
export function SearchGuide({ guide, onClose }) {
  const [tip, setTip] = useState(null);
  const [fallback, setFallback] = useState(false);
  const closeRef = useRef(onClose);

  useEffect(() => {
    closeRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    setTip(null);
    setFallback(false);
    if (!guide) return undefined;

    let target = null;
    let settled = false;
    let missingTimer = 0;
    let syncTimer = 0;
    let autoCloseTimer = 0;

    const removeFocus = () => {
      target?.classList.remove("search-guide-target");
    };

    const ensureTarget = () => {
      const next = document.querySelector(guide.target);
      if (!next) return null;
      const rect = next.getBoundingClientRect();
      if (rect.width === 0 && rect.height === 0) return null;
      if (next !== target) {
        removeFocus();
        target = next;
        target.classList.add("search-guide-target");
      } else if (!target.classList.contains("search-guide-target")) {
        // 目标被 React 重新渲染替换时 class 会丢，这里补回。
        target.classList.add("search-guide-target");
      }
      return target;
    };

    const place = () => {
      if (!target) return;
      const rect = target.getBoundingClientRect();
      const width = Math.min(340, window.innerWidth - 24);
      const height = 92;
      const header = document.querySelector(".topbar");
      const headerBottom = header ? header.getBoundingClientRect().bottom : 0;
      const safeTop = Math.max(12, headerBottom + 8);
      const safeBottom = window.innerHeight - 16;
      const clampTop = (value) =>
        Math.round(Math.max(safeTop, Math.min(value, safeBottom - height)));
      const clampLeft = (value) =>
        Math.round(Math.max(12, Math.min(value, window.innerWidth - width - 12)));

      const commit = (mode, top, left, nextWidth = width) => {
        const next = {
          mode,
          top: Math.round(top),
          left: Math.round(left),
          width: Math.round(nextWidth),
        };
        setTip((current) =>
          current &&
          current.mode === next.mode &&
          current.top === next.top &&
          current.left === next.left &&
          current.width === next.width
            ? current
            : next,
        );
      };

      const isLarge =
        rect.height >= 300 ||
        rect.top < 0 ||
        rect.bottom > window.innerHeight + 1;

      if (isLarge) {
        commit(
          "corner",
          Math.max(12, headerBottom + 8),
          window.innerWidth - width - 16,
        );
        return;
      }

      // 顶栏内的控件：说明卡片放到顶栏下方、目标右侧，避免压住搜索框和业务日期按钮。
      if (rect.top < headerBottom) {
        commit("below", headerBottom + 8, clampLeft(rect.right - width));
        return;
      }

      const aboveTop = rect.top - 10 - height;
      const belowTop = rect.bottom + 10;
      // 上方差一点点时优先夹到安全区顶部，仍然贴着目标，避免翻到下方压住表格内容。
      const preferAbove = aboveTop >= safeTop - 30;
      const fitBelow = belowTop + height <= safeBottom;
      const top = preferAbove
        ? aboveTop
        : fitBelow
          ? belowTop
          : clampTop(aboveTop);
      // 宽面板（筛选条、业务卡区）把卡片靠左，避免盖住面板标题右侧的刷新/操作按钮。
      const left =
        rect.width > 600
          ? clampLeft(rect.left + 12)
          : clampLeft(rect.right - width);
      commit(preferAbove ? "above" : "below", clampTop(top), left);
    };

    const sync = () => {
      if (!ensureTarget()) return;
      if (!settled) {
        settled = true;
        window.clearTimeout(missingTimer);
        const rect = target.getBoundingClientRect();
        const tall = rect.height > window.innerHeight * 0.6;
        target.scrollIntoView({
          block: tall ? "start" : "center",
          inline: "nearest",
        });
      }
      place();
    };

    sync();
    syncTimer = window.setInterval(sync, 250);
    missingTimer = window.setTimeout(() => {
      if (!settled) setFallback(true);
    }, 2600);
    autoCloseTimer = window.setTimeout(() => closeRef.current?.(), 8000);

    const handleKeyDown = (event) => {
      if (event.key === "Escape") closeRef.current?.();
    };
    window.addEventListener("keydown", handleKeyDown);

    return () => {
      window.clearInterval(syncTimer);
      window.clearTimeout(missingTimer);
      window.clearTimeout(autoCloseTimer);
      window.removeEventListener("keydown", handleKeyDown);
      removeFocus();
    };
  }, [guide]);

  if (!guide) return null;

  const dismiss = () => closeRef.current?.();

  return (
    <>
      {tip && (
        <div
          className={`search-guide-tip is-${tip.mode}`}
          style={{ top: tip.top, left: tip.left, width: tip.width }}
          role="status"
        >
          <span className="search-guide-path">{guide.path}</span>
          <strong>{guide.label}</strong>
          <p>{guide.hint || "已切换到目标页面，请按页面提示继续操作。"}</p>
          <div className="search-guide-actions">
            <span>{tip.mode === "corner" ? "已高亮目标区域" : "已高亮目标位置"}</span>
            <button type="button" onClick={dismiss}>
              知道了
            </button>
          </div>
        </div>
      )}
      {!tip && fallback && (
        <div className="search-guide-tip is-corner is-fallback" role="status">
          <span className="search-guide-path">{guide.path}</span>
          <strong>{guide.label}</strong>
          <p>{guide.hint || "已切换到目标页面，请按页面提示继续操作。"}</p>
          <div className="search-guide-actions">
            <span>页面已切换</span>
            <button type="button" onClick={dismiss}>
              知道了
            </button>
          </div>
        </div>
      )}
    </>
  );
}
