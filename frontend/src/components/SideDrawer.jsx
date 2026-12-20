import { useEffect, useId, useRef } from "react";
import { createPortal } from "react-dom";

/**
 * 通用右侧详情抽屉：主内容左移、与页面并排层叠，不使用遮罩。
 *
 * <p>打开时给 `body` 加 `drawer-open`（`wide` 时再加 `drawer-wide`），
 * `.app-frame` 通过 `padding-right` 让出抽屉宽度，因此左侧列表仍可见可点，
 * 可直接切换查看下一条明细。点击关闭按钮或按 `Esc` 关闭。
 *
 * <p>`nested` 用于在已有抽屉之上再叠一层（例如渠道详情里的报文详情）：
 * 默认与下层抽屉并排，页面和下层抽屉一起向左让出宽度；传 `nestedOverlay`
 * 时改为覆盖下层抽屉，页面只让出一份抽屉宽度，避免宽抽屉叠层把主页面挤到不可用。
 * 无论哪种叠层方式，`Esc` 都只交给最上层抽屉。
 */
const bodyClassCounts = {
  "drawer-open": 0,
  "drawer-wide": 0,
  "drawer-nested-open": 0,
  "drawer-nested-overlay": 0,
};

function acquireBodyClass(className) {
  bodyClassCounts[className] = (bodyClassCounts[className] ?? 0) + 1;
  document.body.classList.add(className);
}

function releaseBodyClass(className) {
  const next = Math.max(0, (bodyClassCounts[className] ?? 1) - 1);
  bodyClassCounts[className] = next;
  if (next === 0) {
    document.body.classList.remove(className);
  }
}

export function SideDrawer({
  open,
  title,
  subtitle = null,
  hint = null,
  actions = null,
  wide = false,
  nested = false,
  nestedOverlay = false,
  resetKey = null,
  onClose,
  children,
}) {
  const bodyRef = useRef(null);
  const titleId = useId();
  const onCloseRef = useRef(onClose);

  // 父页面每次渲染都会传入新的 onClose；用 ref 保存最新值，避免叠层类名被反复
  // 移除/添加而触发抽屉位移动画，页面看起来像在来回抖动。
  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key !== "Escape") return;
      // 若当前有模态弹窗盖在抽屉之上，把 Esc 留给顶层弹窗，不同时关闭底层抽屉。
      if (document.querySelector(".dialog-layer")) return;
      // 叠层抽屉先收到 Esc，阻止下层抽屉同时关闭。
      if (nested) event.stopPropagation();
      onCloseRef.current();
    };
    document.addEventListener("keydown", handleKeyDown, nested ? { capture: true } : false);
    const acquired = [];
    if (!nested) {
      acquireBodyClass("drawer-open");
      acquired.push("drawer-open");
      if (wide) {
        acquireBodyClass("drawer-wide");
        acquired.push("drawer-wide");
      }
    } else if (nestedOverlay) {
      // 覆盖式叠层：不再改变页面留白和下层抽屉位置，只把报文抽屉盖在详情抽屉上方。
      acquireBodyClass("drawer-nested-overlay");
      acquired.push("drawer-nested-overlay");
    } else {
      // 并排式叠层：页面和下层抽屉一起向左让出宽度，不互相覆盖。
      acquireBodyClass("drawer-nested-open");
      acquired.push("drawer-nested-open");
    }
    return () => {
      document.removeEventListener(
        "keydown",
        handleKeyDown,
        nested ? { capture: true } : false,
      );
      for (const cls of acquired) {
        releaseBodyClass(cls);
      }
    };
  }, [nested, nestedOverlay, open, wide]);

  useEffect(() => {
    if (open && bodyRef.current) bodyRef.current.scrollTop = 0;
  }, [open, resetKey]);

  if (!open) return null;

  return createPortal(
    <aside
      className={[
        "side-drawer",
        nested ? "side-drawer-nested" : "",
        nested && nestedOverlay ? "side-drawer-nested-overlay" : "",
      ]
        .filter(Boolean)
        .join(" ")}
      role="region"
      aria-labelledby={titleId}
    >
      <header className="side-drawer-header">
        <div>
          <h2 id={titleId}>{title}</h2>
          {subtitle && <p>{subtitle}</p>}
          {hint && <p className="side-drawer-hint">{hint}</p>}
        </div>
        <div className="side-drawer-header-actions">
          {actions}
          <button
            type="button"
            className="ghost side-drawer-close"
            onClick={onClose}
            aria-label="关闭详情抽屉"
          >
            关闭
          </button>
        </div>
      </header>
      <div className="side-drawer-body" ref={bodyRef}>
        {children}
      </div>
    </aside>,
    document.body,
  );
}
