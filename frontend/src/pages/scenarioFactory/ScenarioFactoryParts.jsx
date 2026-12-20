import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { fetchJson } from "../../api/client";
import { formatAmount } from "../../utils/formatters";

export const BILL_TYPE_OPTIONS = [
  { value: "AC01", primary: "银票 / 财票", secondary: "AC01 · 由银行或财务公司承兑" },
  { value: "AC02", primary: "商业承兑汇票", secondary: "AC02 · 由企业自行承兑" },
];

export const SPLIT_FLAG_OPTIONS = [
  { value: "1", primary: "可拆分", secondary: "后续可按金额拆成多张子票分别背书/贴现" },
  { value: "0", primary: "不可拆分", secondary: "整张票据原额流转，不允许拆包" },
];

export const SETTLEMENT_MODE_OPTIONS = [
  { value: "ST02", primary: "线下清算（FOP）", secondary: "资金线下划转，周末/节假日也可正常造票" },
  { value: "ST01", primary: "线上清算（DVP）", secondary: "走票交所票款对付，受节假日与清算窗口限制" },
];

export const BACK_ENDORSE_TYPE_OPTIONS = [
  { value: "DRAWER_RETURN", primary: "出票人回头（A→B→C→↺A）", secondary: "回流至原出票人，命中《票据法》第69条出票人回头" },
  { value: "PRIOR_ENDORSER_RETURN", primary: "前手 / 首手收款人回头（A→B→C→↺B）", secondary: "回流至前手背书人，闭环内后手丧失追索对象资格" },
  { value: "ACCEPTOR_RETURN", primary: "承兑人回头（商票 AC02）", secondary: "自动按商票签发并回流至承兑企业，到期发生混同" },
  { value: "MULTI_LOOP", primary: "多次循环空转回头（2次以上）", secondary: "连续多次在既有前手间回流，点亮星图多次循环红环" },
];

export const SPLIT_BUSINESS_TYPE_OPTIONS = [
  { value: "MIXED", primary: "混合轮转拆包（背书 / 质押 / 贴现）", secondary: "按背书拆包 → 质押拆包 → 贴现拆包交替拆分" },
  { value: "ENDORSEMENT", primary: "背书拆包（NES.006）", secondary: "全部轮次按背书转让逐笔拆出子票" },
  { value: "PLEDGE", primary: "质押拆包（NES.009）", secondary: "全部轮次逐笔拆出子票并完成质押签收" },
  { value: "DISCOUNT", primary: "贴现拆包（NES.007 BC08）", secondary: "全部轮次逐笔拆出子票并向金融机构买断贴现" },
];

export const SPLIT_MODE_OPTIONS = [
  { value: "REMAINDER_CHAIN", primary: "母票连续拆包（剥洋葱，推荐）", secondary: "每轮从母票剩余余额切出一笔，稳定连拆 1~20 次" },
  { value: "CASCADE_CHILD", primary: "子票级联深拆（多级血缘树）", secondary: "优先沿新拆出的可流通背书子票逐级往下深拆" },
];

export const SPLIT_COUNT_QUICK_PICKS = [3, 5, 10, 15, 20];

export const WARP_MODE_OPTIONS = [
  { value: "SET_DUE_OFFSET", primary: "按营业日加减天数（推荐）", secondary: "以当前营业日为基准设新到期日，如 1=明日到期、0=今日到期" },
  { value: "SHIFT_DAYS", primary: "出票/到期日整体平移", secondary: "把原有出票日与到期日同时提前或延后相同天数" },
  { value: "EXACT_DATES", primary: "在日历中指定精确日期", secondary: "手动选择新的出票日和到期日" },
];

export const RUN_STATUS_FILTER_OPTIONS = [
  { value: "COMPLETED", primary: "造票完成", secondary: "全部步骤已执行完毕，票据已生成" },
  { value: "WAITING_EXTERNAL", primary: "待外部签收", secondary: "已发往外部渠道，等待回复或可点代签继续" },
  { value: "FAILED", primary: "执行失败", secondary: "步骤中断，可点查看步骤定位原因" },
];

export const RUNS_PAGE_SIZE_OPTIONS = [10, 20, 50, 100];

export const EXTERNAL_POLICY_LABELS = {
  INTERNAL_ONLY: "仅模拟器内场",
  INTERNAL_BUILD_HANDOFF: "内场造好 → 末步交外部",
  PROXY_AUTO_SIGN: "模拟器代签加速",
  WAIT_REAL_EXTERNAL: "等待外部真实签收",
};

export const TRIGGER_SOURCE_LABELS = {
  WEB_UI: "页面发起",
  API: "接口调用",
};

export function SfBadge({ tone = "neutral", label }) {
  return <span className={`sf-badge tone-${tone}`}>{label || "-"}</span>;
}

export const RUN_STATUS_META = {
  COMPLETED: { label: "造票完成", tone: "ok" },
  WAITING_EXTERNAL: { label: "待外部签收", tone: "warn" },
  RUNNING: { label: "编排中", tone: "info" },
  FAILED: { label: "失败", tone: "error" },
  CANCELED: { label: "已取消", tone: "neutral" },
};

export const STEP_STATUS_META = {
  COMPLETED: { label: "已完成", tone: "ok" },
  PROXY_SIGNED: { label: "模拟器代签", tone: "proxy" },
  WAITING_EXTERNAL: { label: "待外部签收", tone: "warn" },
  PENDING: { label: "执行中", tone: "neutral" },
  FAILED: { label: "失败", tone: "error" },
};

// fetchJson 已收敛至 ../api/client 统一客户端

export function formatBillSubrange(bill) {
  if (!bill) return "-";
  if (bill.subrange) return bill.subrange;
  if (bill.rangeStartNo != null && bill.rangeEndNo != null) {
    return `${String(bill.rangeStartNo).padStart(12, "0")},${String(bill.rangeEndNo).padStart(12, "0")}`;
  }
  return "-";
}

export function formatDueCountdown(daysToDue) {
  if (daysToDue == null || !Number.isFinite(Number(daysToDue))) {
    return null;
  }
  const n = Number(daysToDue);
  if (n === 0) return { label: "今日到期", tone: "warn" };
  if (n < 0) return { label: `已逾期 ${Math.abs(n)} 天`, tone: "error" };
  if (n <= 7) return { label: `剩 ${n} 天`, tone: "warn" };
  return { label: `剩 ${n} 天`, tone: "info" };
}

export function renderHighlightedText(text, keyword) {
  const source = String(text ?? "");
  const needle = String(keyword ?? "").trim();
  if (!needle) return source;
  const idx = source.toLowerCase().indexOf(needle.toLowerCase());
  if (idx < 0) return source;
  return (
    <>
      {source.slice(0, idx)}
      <mark className="sf-pkg-mark">{source.slice(idx, idx + needle.length)}</mark>
      {source.slice(idx + needle.length)}
    </>
  );
}

/**
 * 单票时空机专用：支持粘贴/输入自动识别 30 位票据包号，并实时向后端检索未结清可办票据的下拉选择器。
 */
export function TimeWarpBillCombobox({
  id = "sf-warp-pkg",
  value,
  onChange,
  selectedBill,
  onSelectBill,
  refreshSignal = 0,
}) {
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState([]);
  const [loading, setLoading] = useState(false);
  const [activeIndex, setActiveIndex] = useState(-1);
  const [dropUp, setDropUp] = useState(false);
  const [panelStyle, setPanelStyle] = useState(null);
  const [hasFetched, setHasFetched] = useState(false);

  const rootRef = useRef(null);
  const inputRef = useRef(null);
  const panelRef = useRef(null);
  const seqRef = useRef(0);

  const trimmedValue = String(value ?? "").trim();

  const fetchCandidates = useCallback(
    async (keyword) => {
      const seq = ++seqRef.current;
      setLoading(true);
      try {
        const params = new URLSearchParams();
        if (keyword) params.set("keyword", keyword);
        params.set("limit", "30");
        const data = await fetchJson(
          `/api/test-tools/time-warp/eligible-bills?${params.toString()}`,
        );
        if (seq !== seqRef.current) return;
        const list = Array.isArray(data?.items) ? data.items : [];
        setItems(list);
        setHasFetched(true);
        if (keyword) {
          const exact = list.find((item) => item.packageNo === keyword);
          if (exact) {
            onSelectBill?.(exact);
          } else if (selectedBill && selectedBill.packageNo !== keyword) {
            onSelectBill?.(null);
          }
        }
      } catch {
        if (seq === seqRef.current) {
          setItems([]);
          setHasFetched(true);
        }
      } finally {
        if (seq === seqRef.current) {
          setLoading(false);
        }
      }
    },
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [onSelectBill],
  );

  // 防抖实时查询：输入变化或外部触发刷新时实时更新系统中的未结清票据候选
  useEffect(() => {
    const timer = window.setTimeout(() => {
      fetchCandidates(trimmedValue);
    }, trimmedValue ? 160 : 0);
    return () => window.clearTimeout(timer);
  }, [trimmedValue, refreshSignal, fetchCandidates]);

  useLayoutEffect(() => {
    if (!open) {
      setPanelStyle(null);
      return undefined;
    }
    const updatePosition = () => {
      const rect = rootRef.current?.getBoundingClientRect();
      if (!rect) return;
      const margin = 12;
      const gap = 4;
      const panelWidth = Math.min(
        Math.max(rect.width, 460),
        window.innerWidth - margin * 2,
      );
      const left = Math.max(
        margin,
        Math.min(rect.left, window.innerWidth - panelWidth - margin),
      );
      const spaceBelow = window.innerHeight - rect.bottom - margin - gap;
      const spaceAbove = rect.top - margin - gap;
      const flip = spaceBelow < 240 && spaceAbove > spaceBelow;
      const maxHeight = Math.max(
        180,
        Math.min(340, flip ? spaceAbove : spaceBelow),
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
    const handleScroll = (event) => {
      if (panelRef.current?.contains(event.target)) return;
      updatePosition();
    };
    window.addEventListener("resize", updatePosition);
    window.addEventListener("scroll", handleScroll, true);
    return () => {
      window.removeEventListener("resize", updatePosition);
      window.removeEventListener("scroll", handleScroll, true);
    };
  }, [open]);

  useEffect(() => {
    if (!open) {
      setActiveIndex(-1);
      return undefined;
    }
    const handlePointerDown = (event) => {
      if (
        !rootRef.current?.contains(event.target) &&
        !panelRef.current?.contains(event.target)
      ) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handlePointerDown, true);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
    };
  }, [open]);

  const handleInputChange = (event) => {
    const raw = event.target.value;
    // 自动识别粘贴文本中夹带的 30 位票据包号（如复制了“包号：5000...”或带空格换行）
    const extracted = raw.match(/\d{30}/);
    const nextVal = extracted ? extracted[0] : raw.replace(/\s+/g, "");
    onChange(nextVal);
    if (!nextVal) {
      onSelectBill?.(null);
    } else if (selectedBill && selectedBill.packageNo !== nextVal) {
      onSelectBill?.(null);
    }
    setOpen(true);
    setActiveIndex(0);
  };

  const handleChoose = (item) => {
    onChange(item.packageNo);
    onSelectBill?.(item);
    setOpen(false);
    setActiveIndex(-1);
  };

  const handleKeyDown = (event) => {
    if (event.key === "Escape") {
      if (open) {
        event.preventDefault();
        setOpen(false);
      }
      return;
    }
    if (event.key === "ArrowDown") {
      event.preventDefault();
      if (!open) {
        setOpen(true);
        setActiveIndex(0);
        return;
      }
      if (items.length > 0) {
        setActiveIndex((prev) => (prev + 1) % items.length);
      }
      return;
    }
    if (event.key === "ArrowUp") {
      event.preventDefault();
      if (open && items.length > 0) {
        setActiveIndex((prev) => (prev <= 0 ? items.length - 1 : prev - 1));
      }
      return;
    }
    if (event.key === "Enter" && open && activeIndex >= 0 && items[activeIndex]) {
      event.preventDefault();
      handleChoose(items[activeIndex]);
    }
  };

  const matchedBill =
    selectedBill && selectedBill.packageNo === trimmedValue
      ? selectedBill
      : items.find((item) => item.packageNo === trimmedValue) ?? null;

  const matchedCountdown = matchedBill ? formatDueCountdown(matchedBill.daysToDue) : null;
  const isUnmatchedFullPkg =
    /^\d{30}$/.test(trimmedValue) && hasFetched && !loading && !matchedBill;

  return (
    <div className="sf-field">
      <label htmlFor={id}>选择或输入 30 位票据包号（自动匹配未结清可办票据）</label>
      <div className="sf-pkg-combo" ref={rootRef}>
        <input
          ref={inputRef}
          id={id}
          type="text"
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={open}
          aria-controls={`${id}-listbox`}
          autoComplete="off"
          className="sf-mono sf-pkg-input"
          placeholder="点击下拉浏览系统未结清票据，或输入/粘贴包号片段、渠道号实时筛选"
          value={value}
          onFocus={() => setOpen(true)}
          onClick={() => setOpen(true)}
          onChange={handleInputChange}
          onKeyDown={handleKeyDown}
          required
        />
        <div className="sf-pkg-input-actions">
          {value && (
            <button
              type="button"
              className="sf-pkg-icon-btn"
              title="清空票据包号"
              aria-label="清空票据包号"
              onClick={() => {
                onChange("");
                onSelectBill?.(null);
                setOpen(true);
                inputRef.current?.focus();
              }}
            >
              ×
            </button>
          )}
          <button
            type="button"
            className="sf-pkg-icon-btn"
            title={open ? "收起未结清票据列表" : "展开系统未结清票据列表"}
            aria-label={open ? "收起未结清票据列表" : "展开系统未结清票据列表"}
            onClick={() => {
              setOpen((prev) => !prev);
              inputRef.current?.focus();
            }}
          >
            <svg
              width="12"
              height="12"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              strokeWidth="2.3"
              strokeLinecap="round"
              strokeLinejoin="round"
              style={{
                transform: open ? "rotate(180deg)" : "none",
                transition: "transform 0.14s ease",
              }}
            >
              <polyline points="6 9 12 15 18 9" />
            </svg>
          </button>
        </div>

        {open &&
          panelStyle &&
          createPortal(
            <div
              ref={panelRef}
              id={`${id}-listbox`}
              role="listbox"
              data-popup-layer="true"
              className={`sf-pkg-options is-portal${dropUp ? " open-up" : ""}`}
              style={panelStyle}
            >
              <div className="sf-pkg-options-head">
                <span>
                  {loading
                    ? "正在实时检索系统未结清票据…"
                    : trimmedValue
                      ? `匹配到 ${items.length} 个未结清票据包`
                      : `系统最近未结清可办票据（${items.length} 个，最新优先）`}
                </span>
                <span className="sf-pkg-options-tip">支持包号任意片段 / 粘贴自动提取</span>
              </div>

              {loading && items.length === 0 ? (
                <div className="sf-pkg-empty">正在加载系统未结清票据…</div>
              ) : items.length === 0 ? (
                <div className="sf-pkg-empty">
                  {trimmedValue
                    ? `未找到匹配「${trimmedValue}」的未结清可办票据（已结清/已终止票据已自动过滤）`
                    : "当前系统中暂无未结清票据，可先在「场景造票工厂」一键造票"}
                </div>
              ) : (
                <div className="sf-pkg-options-list">
                  {items.map((item, idx) => {
                    const isSelected = item.packageNo === trimmedValue;
                    const isActive = idx === activeIndex;
                    const countdown = formatDueCountdown(item.daysToDue);
                    return (
                      <button
                        key={item.packageNo}
                        type="button"
                        role="option"
                        aria-selected={isSelected}
                        className={`sf-pkg-option${isSelected ? " is-selected" : ""}${
                          isActive ? " is-active" : ""
                        }`}
                        onMouseEnter={() => setActiveIndex(idx)}
                        onMouseDown={(event) => {
                          event.preventDefault();
                          handleChoose(item);
                        }}
                      >
                        <div className="sf-pkg-option-top">
                          <span className="sf-pkg-option-no sf-mono">
                            {renderHighlightedText(item.packageNo, trimmedValue)}
                          </span>
                          <span className="sf-pkg-option-tags">
                            <SfBadge tone="neutral" label={item.billTypeLabel || item.billType} />
                            <SfBadge
                              tone="info"
                              label={`${item.billStatus || "-"}/${item.circulationFlag || "-"}`}
                            />
                            {countdown && (
                              <SfBadge tone={countdown.tone} label={countdown.label} />
                            )}
                            {item.hasActiveRepoDiscount && (
                              <SfBadge tone="proxy" label="回购贴现" />
                            )}
                          </span>
                        </div>
                        <div className="sf-pkg-option-sub">
                          <span>
                            金额 <strong>{formatAmount(item.totalFaceAmount)}</strong>
                          </span>
                          <span>
                            日期 {item.issueDate || "-"} ~ {item.dueDate || "-"}
                          </span>
                          <span>
                            持票渠道 {item.holderChannelCode || "-"}
                          </span>
                          {item.activeBillCount > 1 && (
                            <span>共 {item.activeBillCount} 张未结清子票</span>
                          )}
                          {item.hasActiveRepoDiscount && (
                            <span>
                              回购窗口 {item.repoOpenDate || "-"} ~ {item.repoDueDate || "-"}
                            </span>
                          )}
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>,
            document.body,
          )}
      </div>

      {matchedBill ? (
        <div className="sf-warp-selected-card">
          <div className="sf-warp-selected-head">
            <span className="sf-warp-selected-title">
              ✓ 已自动识别未结清票据
            </span>
            <span className="sf-pkg-option-tags">
              <SfBadge tone="neutral" label={matchedBill.billTypeLabel || matchedBill.billType} />
              <SfBadge
                tone="ok"
                label={`${matchedBill.billStatus || "-"}/${matchedBill.circulationFlag || "-"}`}
              />
              {matchedCountdown && (
                <SfBadge tone={matchedCountdown.tone} label={matchedCountdown.label} />
              )}
              {matchedBill.hasActiveRepoDiscount && (
                <SfBadge tone="proxy" label="含有效回购贴现" />
              )}
            </span>
          </div>
          <div className="sf-warp-selected-meta">
            <span>
              票面总额：<strong>{formatAmount(matchedBill.totalFaceAmount)}</strong>
              {matchedBill.activeBillCount > 1 ? `（${matchedBill.activeBillCount} 张子票）` : ""}
            </span>
            <span>
              当前日期：
              <strong className="sf-mono">
                {matchedBill.issueDate || "-"} ~ {matchedBill.dueDate || "-"}
              </strong>
            </span>
            <span>
              持票渠道：<strong className="sf-mono">{matchedBill.holderChannelCode || "-"}</strong>
            </span>
            {matchedBill.hasActiveRepoDiscount && (
              <span>
                回购窗口：
                <strong className="sf-mono">
                  {matchedBill.repoOpenDate || "-"} ~ {matchedBill.repoDueDate || "-"}
                </strong>
              </span>
            )}
          </div>
        </div>
      ) : isUnmatchedFullPkg ? (
        <small className="sf-field-hint sf-field-hint-warn">
          未在系统未结清可办票据中找到该 30 位包号（可能已结清/终止或不存在），建议从下拉列表直接选取。
        </small>
      ) : (
        <small className="sf-field-hint">
          输入包号任意片段（如后 6 位）或直接粘贴整段文本，下拉框会实时筛选系统中未结清的可办票据并自动识别。
        </small>
      )}
    </div>
  );
}

export function parsePartyKey(key) {
  if (!key || !key.includes("::")) return { channelCode: null, participantCode: null };
  const [channelCode, participantCode] = key.split("::");
  return { channelCode: channelCode || null, participantCode: participantCode || null };
}

export function makePartyKey(channelCode, participantCode) {
  if (!channelCode || !participantCode) return "";
  return `${channelCode}::${participantCode}`;
}

/**
 * 词块就地编辑 Portal 浮层：自动避让视口边界，且点击内部 FilterCombobox 弹层时不会误关。
 */
export function TokenPopover({ anchorRect, title, wide = false, onClose, children }) {
  const panelRef = useRef(null);
  const [pos, setPos] = useState(null);

  useLayoutEffect(() => {
    if (!anchorRect) return;
    const margin = 12;
    const width = Math.min(wide ? 440 : 340, window.innerWidth - margin * 2);
    const left = Math.max(margin, Math.min(anchorRect.left, window.innerWidth - width - margin));
    const estHeight = wide ? 360 : 250;
    const spaceBelow = window.innerHeight - anchorRect.bottom - margin;
    const top =
      spaceBelow < estHeight && anchorRect.top > spaceBelow
        ? Math.max(margin, anchorRect.top - Math.min(estHeight, anchorRect.top - margin) - 6)
        : Math.min(anchorRect.bottom + 8, window.innerHeight - margin - 140);
    setPos({ left, top, width });
  }, [anchorRect, wide]);

  useEffect(() => {
    const handlePointerDown = (event) => {
      const target = event.target;
      if (panelRef.current?.contains(target)) return;
      if (target?.closest?.('.filter-combobox-options, [data-popup-layer="true"]')) return;
      onClose?.();
    };
    const handleKeyDown = (event) => {
      if (event.key === "Escape") onClose?.();
    };
    document.addEventListener("mousedown", handlePointerDown, true);
    document.addEventListener("keydown", handleKeyDown);
    return () => {
      document.removeEventListener("mousedown", handlePointerDown, true);
      document.removeEventListener("keydown", handleKeyDown);
    };
  }, [onClose]);

  if (!anchorRect || !pos) return null;
  return createPortal(
    <div
      ref={panelRef}
      className={`sf-token-popover${wide ? " is-wide" : ""}`}
      style={{ left: pos.left, top: pos.top, width: pos.width }}
    >
      <div className="sf-popover-head">
        <span className="sf-popover-title">{title}</span>
        <button type="button" className="sf-popover-close" onClick={onClose} aria-label="关闭">
          ×
        </button>
      </div>
      {children}
    </div>,
    document.body,
  );
}

/**
 * 测试工具分组：场景造票工厂（三方案融合自由组合工作台）与单票时空机。
 */
