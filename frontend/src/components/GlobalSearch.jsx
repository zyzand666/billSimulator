import { memo, useCallback, useEffect, useMemo, useRef, useState } from "react";
import { unlockAchievement } from "../utils/achievements";

let searchIndexModulePromise = null;
function loadSearchIndexModule() {
  if (!searchIndexModulePromise) {
    searchIndexModulePromise = import("../constants/searchIndex");
  }
  return searchIndexModulePromise;
}

/**
 * 顶栏全局搜索。
 *
 * 本地索引页面、页内功能、业务流程和结构化编号（票据包号/消息 ID/渠道号）。
 * 索引模块（~48KB）延迟至首次聚焦或按下 Ctrl/⌘+K 时按需加载，避免拖累首屏。
 */
export const GlobalSearch = memo(function GlobalSearch({ onNavigate }) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState("");
  const [activeIndex, setActiveIndex] = useState(0);
  const [indexModule, setIndexModule] = useState(null);
  const inputRef = useRef(null);
  const wrapperRef = useRef(null);

  const ensureIndexLoaded = useCallback(() => {
    if (indexModule) return;
    loadSearchIndexModule().then((mod) => setIndexModule(mod));
  }, [indexModule]);

  const results = useMemo(() => {
    if (!indexModule) return [];
    return indexModule.searchEntries(query);
  }, [indexModule, query]);
  const kindLabels = indexModule?.SEARCH_KIND_LABELS ?? {};

  useEffect(() => {
    const handleKeyDown = (event) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        ensureIndexLoaded();
        setOpen(true);
        inputRef.current?.focus();
        inputRef.current?.select();
      }
      if (event.key === "Escape") {
        setOpen(false);
      }
    };
    window.addEventListener("keydown", handleKeyDown);
    return () => window.removeEventListener("keydown", handleKeyDown);
  }, [ensureIndexLoaded]);

  useEffect(() => {
    const handlePointerDown = (event) => {
      if (!wrapperRef.current?.contains(event.target)) setOpen(false);
    };
    document.addEventListener("mousedown", handlePointerDown);
    return () => document.removeEventListener("mousedown", handlePointerDown);
  }, []);

  useEffect(() => {
    setActiveIndex(0);
  }, [query]);

  useEffect(() => {
    if (!open) return;
    const option = document.getElementById(
      `global-search-option-${activeIndex}`,
    );
    option?.scrollIntoView({ block: "nearest" });
  }, [activeIndex, open]);

  const choose = (entry) => {
    if (!entry) return;
    setOpen(false);
    setQuery("");
    // 跳转后主动失焦，避免用户再次按 Enter 时又选中默认入口。
    inputRef.current?.blur();
    unlockAchievement("quick-search-geek", {
      context: `定位「${entry?.title || entry?.label || "目标页面"}」`,
    });
    onNavigate?.(entry);
  };

  const handleInputKeyDown = (event) => {
    if (event.nativeEvent?.isComposing) return;
    if (event.key === "ArrowDown") {
      event.preventDefault();
      if (!open) {
        setOpen(true);
        return;
      }
      setActiveIndex((current) => Math.min(current + 1, results.length - 1));
    } else if (event.key === "ArrowUp") {
      event.preventDefault();
      setActiveIndex((current) => Math.max(current - 1, 0));
    } else if (event.key === "Enter") {
      event.preventDefault();
      choose(results[activeIndex]);
    }
  };

  const groups = [];
  results.forEach((entry, index) => {
    const last = groups[groups.length - 1];
    if (last?.kind === entry.kind) {
      last.items.push({ entry, index });
    } else {
      groups.push({ kind: entry.kind, items: [{ entry, index }] });
    }
  });

  return (
    <div className="global-search" ref={wrapperRef}>
      <div className={`global-search-field ${open ? "is-open" : ""}`}>
        <svg
          className="global-search-icon"
          viewBox="0 0 20 20"
          fill="none"
          stroke="currentColor"
          strokeWidth="1.6"
          strokeLinecap="round"
          aria-hidden="true"
        >
          <circle cx="9" cy="9" r="5.5" />
          <path d="m13.3 13.3 3.7 3.7" />
        </svg>
        <input
          ref={inputRef}
          type="text"
          role="combobox"
          aria-label="搜索页面、功能或关键字"
          aria-expanded={open}
          aria-controls="global-search-results"
          aria-autocomplete="list"
          aria-activedescendant={
            open && results[activeIndex]
              ? `global-search-option-${activeIndex}`
              : undefined
          }
          autoComplete="off"
          value={query}
          placeholder="搜索页面 / 功能 / 关键字"
          onFocus={() => {
            ensureIndexLoaded();
            setOpen(true);
          }}
          onChange={(event) => {
            ensureIndexLoaded();
            setQuery(event.target.value);
            setOpen(true);
          }}
          onKeyDown={handleInputKeyDown}
        />
        {query ? (
          <button
            type="button"
            className="global-search-clear"
            aria-label="清空搜索"
            onClick={() => {
              setQuery("");
              inputRef.current?.focus();
            }}
          >
            ×
          </button>
        ) : (
          <kbd className="global-search-kbd">Ctrl K</kbd>
        )}
      </div>

      {open && (
        <div
          className="global-search-pop"
          id="global-search-results"
          role="listbox"
          aria-label="搜索结果"
        >
          <div className="global-search-hint">
            页面、功能动作、报文流程、通知场景，也可以直接粘贴 30 位票据包号或 6 位渠道号
          </div>
          {groups.map((group) => (
            <div key={group.kind} className="global-search-group">
              <div className="global-search-group-label">
                {kindLabels[group.kind] ?? "结果"}
              </div>
              {group.items.map(({ entry, index }) => (
                <button
                  key={entry.id}
                  type="button"
                  id={`global-search-option-${index}`}
                  role="option"
                  aria-selected={index === activeIndex}
                  className={`global-search-item ${
                    index === activeIndex ? "is-active" : ""
                  }`.trim()}
                  onMouseEnter={() => setActiveIndex(index)}
                  onClick={() => choose(entry)}
                >
                  <span className="global-search-item-text">
                    <strong>{entry.label}</strong>
                    <small>{entry.path}</small>
                  </span>
                  {entry.guide && (
                    <span className="global-search-item-badge">定位</span>
                  )}
                  <span className="global-search-item-enter" aria-hidden="true">
                    ↵
                  </span>
                </button>
              ))}
            </div>
          ))}
          {!indexModule ? (
            <p className="global-search-empty">正在加载搜索索引…</p>
          ) : (
            results.length === 0 && (
              <p className="global-search-empty">
                没有匹配的页面或功能，试试「日终」「CCM013」「登录」或 30 位票据包号
              </p>
            )
          )}
          <div className="global-search-foot">
            <span>↑↓ 选择</span>
            <span>Enter 跳转</span>
            <span>Esc 关闭</span>
          </div>
        </div>
      )}
    </div>
  );
});
