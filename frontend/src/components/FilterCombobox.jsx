import {
  memo,
  useEffect,
  useId,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { createPortal } from "react-dom";

/**
 * 两行式下拉框（筛选条与弹窗共用）。
 *
 * <p>职责契约：只负责“值 → 显示文本”的映射、展开/收起和键盘选择，不发起请求，也不改写业务值；
 * 具体选项由调用方传入，选中后仍以原始代码回传。
 * <p>结构说明：触发器外观沿用全站“云隙 Glass”下拉；展开面板通过 Portal 挂载到 `document.body`
 * 并采用 `position: fixed` 定位，既避免被较矮弹窗或滚动容器裁切（如提示承兑等单卡弹窗），
 * 也不会撑出滚动条导致弹窗输入框宽度瞬间变窄再弹回。
 * <p>关键不变量：空值只表示“全部/请选择”这一项，不得当成普通候选提交；下方空间不足时向上展开。
 *
 * @param {object} props 组件属性。
 * @param {string} props.id 触发器元素 id，同时用于派生面板 id。
 * @param {string} [props.label] 条件名称；紧凑工具条或弹窗自定义标签时可省略。
 * @param {string} [props.ariaLabel] 省略 `label` 时给触发器的无障碍名称。
 * @param {string} props.value 当前选中的代码，空字符串表示“全部/请选择”。
 * @param {(value: string) => void} props.onChange 选择回调，回传代码。
 * @param {Array<{value: string, primary: string, secondary?: string}>} props.options 候选列表。
 * @param {string} props.emptyLabel “全部/请选择”选项文案。
 * @param {boolean} [props.compact] 紧凑模式：日终运行记录等工具条，28px 高、10px 字号。
 * @param {"filter"|"dialog"} [props.variant] 外观变体，默认 `filter`。
 * @param {boolean} [props.disabled] 是否禁用触发器。
 * @param {React.ReactNode} [props.hint] 触发器下方的说明文字（弹窗常用）。
 * @param {string} [props.fieldClassName] 外层字段容器类名，默认筛选条字段样式。
 *
 * @returns {JSX.Element} 两行式下拉框。
 */
export const FilterCombobox = memo(function FilterCombobox({
  id,
  label,
  ariaLabel,
  value,
  onChange,
  options,
  emptyLabel = "全部",
  compact = false,
  variant = "filter",
  disabled = false,
  hint,
  fieldClassName,
  includeEmpty = true,
  searchable = false,
  searchValue,
  onSearchChange,
  searchPlaceholder = "输入关键词搜索…",
  emptySearchLabel = "未匹配到符合关键词的选项",
  loading = false,
  totalCount = null,
  hasMore = false,
  onLoadMore,
  selectedOption = null,
}) {
  const fallbackId = useId();
  const resolvedId =
    id || `filter-combobox-${fallbackId.replace(/[^a-zA-Z0-9_-]/g, "")}`;
  const [open, setOpen] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [dropUp, setDropUp] = useState(false);
  const [panelStyle, setPanelStyle] = useState(null);
  const [localSearch, setLocalSearch] = useState("");
  const rootRef = useRef(null);
  const triggerRef = useRef(null);
  const panelRef = useRef(null);
  const searchInputRef = useRef(null);
  const listRef = useRef(null);

  const isRemoteSearch = typeof onSearchChange === "function";
  const effectiveSearch = isRemoteSearch ? (searchValue ?? "") : localSearch;

  // 筛选条带“全部…”，弹窗中不允许清空的选择框用 includeEmpty=false 关掉这一项。
  const normalizedOptions = useMemo(() => {
    const mapped = (options ?? []).map((option) => ({
      ...option,
      primary: option.primary ?? option.label ?? String(option.value ?? ""),
    }));
    if (!searchable || isRemoteSearch || !effectiveSearch.trim()) {
      return mapped;
    }
    const needle = effectiveSearch.trim().toLowerCase();
    return mapped.filter(
      (option) =>
        String(option.primary ?? "").toLowerCase().includes(needle) ||
        String(option.secondary ?? "").toLowerCase().includes(needle) ||
        String(option.value ?? "").toLowerCase().includes(needle),
    );
  }, [options, searchable, isRemoteSearch, effectiveSearch]);
  const allOptions = useMemo(
    () =>
      includeEmpty
        ? [{ value: "", primary: emptyLabel }, ...normalizedOptions]
        : normalizedOptions,
    [emptyLabel, includeEmpty, normalizedOptions],
  );
  const selectedIndex = allOptions.findIndex((option) => option.value === value);
  const selected =
    selectedIndex >= 0
      ? allOptions[selectedIndex]
      : value && selectedOption && selectedOption.value === value
        ? {
            ...selectedOption,
            primary:
              selectedOption.primary ??
              selectedOption.label ??
              String(selectedOption.value ?? ""),
          }
        : includeEmpty
          ? allOptions[0]
          : null;

  useLayoutEffect(() => {
    if (!open) {
      setPanelStyle(null);
      return undefined;
    }

    const updatePosition = () => {
      const rect = rootRef.current?.getBoundingClientRect();
      if (!rect) return;
      const scrollHost = rootRef.current?.closest(
        ".form-dialog-body, .dialog-card, .side-drawer-body, .sr-modal-body",
      );
      if (scrollHost) {
        const hostRect = scrollHost.getBoundingClientRect();
        if (rect.bottom < hostRect.top || rect.top > hostRect.bottom) {
          setOpen(false);
          return;
        }
      }
      const margin = 12;
      const gap = 4;
      const panelWidth = Math.min(
        compact ? Math.max(rect.width, 214) : rect.width,
        window.innerWidth - margin * 2,
      );
      const left = Math.max(
        margin,
        Math.min(rect.left, window.innerWidth - panelWidth - margin),
      );
      const spaceBelow = window.innerHeight - rect.bottom - margin - gap;
      const spaceAbove = rect.top - margin - gap;
      const flip = spaceBelow < 220 && spaceAbove > spaceBelow;
      const maxHeight = Math.max(
        180,
        Math.min(searchable ? 360 : 300, flip ? spaceAbove : spaceBelow),
      );
      setDropUp(flip);
      setPanelStyle(
        flip
          ? {
              left,
              bottom: window.innerHeight - rect.top + gap,
              width: panelWidth,
              maxHeight,
            }
          : {
              left,
              top: rect.bottom + gap,
              width: panelWidth,
              maxHeight,
            },
      );
    };

    updatePosition();
    let rafId = null;
    const scheduleUpdate = () => {
      if (rafId !== null) return;
      rafId = window.requestAnimationFrame(() => {
        rafId = null;
        updatePosition();
      });
    };
    const handleScroll = (event) => {
      if (panelRef.current?.contains(event.target)) return;
      scheduleUpdate();
    };
    window.addEventListener("resize", scheduleUpdate);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      window.removeEventListener("resize", scheduleUpdate);
      window.removeEventListener("scroll", handleScroll, true);
      if (rafId !== null) {
        window.cancelAnimationFrame(rafId);
      }
    };
  }, [open, compact, searchable]);

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1);
      if (!isRemoteSearch) {
        setLocalSearch("");
      }
      return undefined;
    }
    setActiveIndex(selectedIndex < 0 ? 0 : selectedIndex);
    if (searchable) {
      window.requestAnimationFrame(() => {
        searchInputRef.current?.focus();
      });
    }
    const handlePointerDown = (event) => {
      if (
        !rootRef.current?.contains(event.target) &&
        !panelRef.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    };
    const handleGlobalKeyDown = (event) => {
      if (event.key === "Escape") {
        event.preventDefault();
        event.stopPropagation();
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    // 捕获阶段监听：优先收起下拉面板而不误关外层弹窗，同时兼容阻断冒泡的弹窗卡片。
    document.addEventListener("mousedown", handlePointerDown, true);
    document.addEventListener("keydown", handleGlobalKeyDown, true);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
      document.removeEventListener("keydown", handleGlobalKeyDown, true);
    };
    // selectedIndex 变化时只用于初始化高亮，不重复绑定监听。
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [open]);

  const choose = (nextValue) => {
    onChange(nextValue);
    setOpen(false);
  };

  const handleKeyDown = (event) => {
    if (event.key === "Escape") {
      if (open) {
        event.preventDefault();
        event.stopPropagation();
        setOpen(false);
      }
      return;
    }
    if (event.key === "Tab") {
      setOpen(false);
      return;
    }
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      if (!open) {
        setOpen(true);
        return;
      }
      const step = event.key === "ArrowDown" ? 1 : -1;
      setActiveIndex((current) => {
        const start = current < 0 ? selectedIndex : current;
        const next = start + step;
        const clamped =
          next < 0
            ? allOptions.length - 1
            : next >= allOptions.length
              ? 0
              : next;
        const activeEl = panelRef.current?.querySelector(
          `#${CSS.escape(`${resolvedId}-option-${clamped}`)}`,
        );
        activeEl?.scrollIntoView({ block: "nearest" });
        return clamped;
      });
      return;
    }
    if (event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      if (!open) {
        setOpen(true);
        return;
      }
      if (activeIndex >= 0 && allOptions[activeIndex]) {
        choose(allOptions[activeIndex].value);
      }
    }
  };

  const baseFieldClass =
    fieldClassName ??
    (variant === "dialog"
      ? "dialog-field filter-combobox-field"
      : "filter-field filter-combobox-field");

  const handleSearchInputChange = (nextQuery) => {
    if (isRemoteSearch) {
      onSearchChange(nextQuery);
    } else {
      setLocalSearch(nextQuery);
    }
    setActiveIndex(0);
  };

  const handleSearchKeyDown = (event) => {
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      setOpen(false);
      triggerRef.current?.focus();
      return;
    }
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      if (allOptions.length === 0) return;
      const step = event.key === "ArrowDown" ? 1 : -1;
      setActiveIndex((current) => {
        const start = current < 0 ? 0 : current;
        const next = start + step;
        const clamped =
          next < 0
            ? allOptions.length - 1
            : next >= allOptions.length
              ? 0
              : next;
        const activeEl = panelRef.current?.querySelector(
          `#${CSS.escape(`${resolvedId}-option-${clamped}`)}`,
        );
        activeEl?.scrollIntoView({ block: "nearest" });
        return clamped;
      });
      return;
    }
    if (event.key === "Enter") {
      event.preventDefault();
      if (activeIndex >= 0 && allOptions[activeIndex]) {
        choose(allOptions[activeIndex].value);
      }
    }
  };

  const handleListScroll = (event) => {
    if (!hasMore || loading || typeof onLoadMore !== "function") return;
    const el = event.currentTarget;
    if (el.scrollHeight - el.scrollTop - el.clientHeight < 48) {
      onLoadMore();
    }
  };

  const renderOptions = () =>
    allOptions.map((option, index) => {
      const isSelected = option.value === value;
      return (
        <button
          key={option.value || "__empty"}
          id={`${resolvedId}-option-${index}`}
          type="button"
          role="option"
          aria-selected={isSelected}
          className={`filter-combobox-option${
            isSelected ? " selected" : ""
          }${index === activeIndex ? " active" : ""}`}
          onMouseEnter={() => setActiveIndex(index)}
          onClick={() => choose(option.value)}
        >
          <span className="combobox-option-primary">{option.primary}</span>
          {option.secondary ? (
            <span className="combobox-option-secondary">{option.secondary}</span>
          ) : null}
        </button>
      );
    });

  return (
    <div
      className={`${baseFieldClass}${compact ? " filter-combobox-field-compact" : ""}`}
    >
      {label ? <span id={`${resolvedId}-label`}>{label}</span> : null}
      <div className="filter-combobox" ref={rootRef}>
        <button
          ref={triggerRef}
          type="button"
          id={resolvedId}
          role="combobox"
          aria-haspopup="listbox"
          aria-expanded={open}
          aria-controls={`${resolvedId}-options`}
          aria-activedescendant={
            open && activeIndex >= 0
              ? `${resolvedId}-option-${activeIndex}`
              : undefined
          }
          aria-labelledby={
            label ? `${resolvedId}-label ${resolvedId}-value` : undefined
          }
          aria-label={label ? undefined : ariaLabel || emptyLabel}
          disabled={disabled}
          className={`filter-combobox-trigger${
            variant === "dialog" ? " filter-combobox-trigger-dialog" : ""
          }${compact ? " filter-combobox-trigger-compact" : ""}`}
          onClick={() => setOpen((current) => !current)}
          onKeyDown={handleKeyDown}
          onBlur={(event) => {
            // 焦点移出组件（Tab、点击其他控件）时收起；移到 Portal 面板或滚动条不算移出。
            if (
              !rootRef.current?.contains(event.relatedTarget) &&
              !panelRef.current?.contains(event.relatedTarget)
            ) {
              setOpen(false);
            }
          }}
        >
          <span
            id={`${resolvedId}-value`}
            className={`filter-combobox-value${
              selected && (selected.value !== "" || !includeEmpty)
                ? ""
                : " placeholder"
            }`}
          >
            {selected ? selected.primary : emptyLabel}
          </span>
        </button>
        {open &&
          panelStyle &&
          createPortal(
            <div
              ref={panelRef}
              tabIndex={-1}
              className={`combobox-options filter-combobox-options is-portal${
                dropUp ? " open-up" : ""
              }${searchable ? " is-searchable" : ""}`}
              id={`${resolvedId}-options`}
              role="listbox"
              data-popup-layer="true"
              style={panelStyle}
              aria-labelledby={label ? `${resolvedId}-label` : undefined}
              aria-label={label ? undefined : ariaLabel || emptyLabel}
            >
              {searchable ? (
                <>
                  <div className="filter-combobox-search-bar">
                    <input
                      ref={searchInputRef}
                      type="text"
                      className="filter-combobox-search-input"
                      value={effectiveSearch}
                      placeholder={searchPlaceholder}
                      aria-label={searchPlaceholder}
                      autoComplete="off"
                      onChange={(event) =>
                        handleSearchInputChange(event.target.value)
                      }
                      onKeyDown={handleSearchKeyDown}
                    />
                    {effectiveSearch ? (
                      <button
                        type="button"
                        className="filter-combobox-search-clear"
                        aria-label="清空搜索"
                        onClick={() => {
                          handleSearchInputChange("");
                          searchInputRef.current?.focus();
                        }}
                      >
                        ×
                      </button>
                    ) : null}
                    {typeof totalCount === "number" ? (
                      <span className="filter-combobox-count-meta">
                        {loading ? "检索中…" : `共 ${totalCount} 条`}
                      </span>
                    ) : loading ? (
                      <span className="filter-combobox-count-meta">加载中…</span>
                    ) : null}
                  </div>
                  <div
                    ref={listRef}
                    className="filter-combobox-scroll-list"
                    onScroll={handleListScroll}
                  >
                    {normalizedOptions.length === 0 && !loading ? (
                      <div className="filter-combobox-empty">
                        {effectiveSearch.trim()
                          ? emptySearchLabel
                          : emptyLabel}
                      </div>
                    ) : (
                      renderOptions()
                    )}
                    {hasMore ? (
                      <button
                        type="button"
                        className="filter-combobox-load-more"
                        disabled={loading}
                        onClick={() => onLoadMore?.()}
                      >
                        {loading
                          ? "正在加载更多…"
                          : `加载更多（已显示 ${normalizedOptions.length}${
                              typeof totalCount === "number"
                                ? ` / ${totalCount}`
                                : ""
                            }）`}
                      </button>
                    ) : null}
                  </div>
                </>
              ) : (
                renderOptions()
              )}
            </div>,
            document.body,
          )}
      </div>
      {hint ? <small className="dialog-field-hint">{hint}</small> : null}
    </div>
  );
});
