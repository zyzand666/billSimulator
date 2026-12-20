import { Fragment, useEffect, useRef, useState } from "react";
import { formatAmount } from "../utils/formatters";
import "../styles/formulaAbacus.css";

/**
 * 平滑数值滚动（200ms cubic ease-out），用于金额/利率变动时的实时算盘动效。
 */
function useAnimatedNumber(target) {
  const numericTarget = Number.isFinite(Number(target)) ? Number(target) : 0;
  const [display, setDisplay] = useState(numericTarget);
  const prevRef = useRef(numericTarget);

  useEffect(() => {
    const startVal = prevRef.current;
    const diff = numericTarget - startVal;
    if (Math.abs(diff) < 0.00001) {
      setDisplay(numericTarget);
      prevRef.current = numericTarget;
      return undefined;
    }
    const duration = 200;
    const startTime = performance.now();
    let rafId = null;
    const tick = (now) => {
      const progress = Math.min(1, (now - startTime) / duration);
      const eased = 1 - Math.pow(1 - progress, 3);
      const current = startVal + diff * eased;
      setDisplay(current);
      if (progress < 1) {
        rafId = window.requestAnimationFrame(tick);
      } else {
        prevRef.current = numericTarget;
      }
    };
    rafId = window.requestAnimationFrame(tick);
    return () => {
      if (rafId != null) window.cancelAnimationFrame(rafId);
      prevRef.current = numericTarget;
    };
  }, [numericTarget]);

  return display;
}

function RollingCurrency({ value }) {
  const animated = useAnimatedNumber(value);
  return <>¥{formatAmount(Number(animated.toFixed(2)))}</>;
}

function RollingRate({ value }) {
  const animated = useAnimatedNumber(value);
  return <>{(animated * 100).toFixed(2)}%</>;
}

/**
 * 业务金额 & 利率公式“双色实时算盘条”（精简高密度版）：
 * - 第 1 行：核心滚动金额（实付 SetAmt、应付利息 PayInt、可选到期 SetAmt2 与收益率）+ 基准 BP；
 * - 第 2 行：单行双色资金比例微条（两侧直接内联百分比，极低垂直占用）；
 * - 第 3 行（非 compact 时显示）：交互式公式芯片，悬停可反向点亮弹窗中对应输入框。
 */
export function TradeFormulaAbacus({
  title = "实时定价算盘",
  basisLabel = "",
  principalAmount = 0,
  payInt = 0,
  setAmt = 0,
  setAmt2 = null,
  yieldRate = null,
  rate = null,
  days = null,
  yearDays = 360,
  principalLabel = "本金",
  rateLabel = "利率",
  daysLabel = "天数",
  fieldTargets = {},
  compact = false,
}) {
  const highlightedElRef = useRef(null);

  const clearTargetHighlight = () => {
    if (highlightedElRef.current) {
      highlightedElRef.current.classList.remove("abacus-target-highlight");
      highlightedElRef.current = null;
    }
  };

  useEffect(() => () => clearTargetHighlight(), []);

  const highlightTarget = (targetId) => {
    clearTargetHighlight();
    if (!targetId) return;
    const el = document.getElementById(targetId);
    if (el) {
      el.classList.add("abacus-target-highlight");
      highlightedElRef.current = el;
    }
  };

  const base = Math.max(0.01, Number(principalAmount || setAmt + payInt || 0));
  const safeInt = Math.max(0, Number(payInt || 0));
  const safeNet = Math.max(0, Number(setAmt || 0));
  const realIntPct = Math.min(100, Math.max(0, (safeInt / base) * 100));
  const realNetPct = Math.max(0, 100 - realIntPct);
  const visualIntPct = safeInt > 0 ? Math.max(5, Math.min(50, realIntPct)) : 0;
  const visualNetPct = 100 - visualIntPct;

  const rateNum = Number(rate);
  const rateValid = rate != null && Number.isFinite(rateNum);
  const rateBp = rateValid ? Math.round(rateNum * 10000) : null;

  const formulaTokens = [];
  if (principalAmount > 0) {
    formulaTokens.push({
      key: "principal",
      tag: principalLabel,
      value: `¥${formatAmount(principalAmount)}`,
      targetId: fieldTargets.principal,
    });
  }
  if (rateValid) {
    formulaTokens.push({
      key: "rate",
      tag: rateLabel,
      value: `${(rateNum * 100).toFixed(2)}%`,
      targetId: fieldTargets.rate,
    });
  }
  if (days != null && Number(days) > 0) {
    formulaTokens.push({
      key: "days",
      tag: daysLabel,
      value: `${days}天`,
      targetId: fieldTargets.days,
    });
  }

  return (
    <div
      className={`abacus-card${compact ? " is-compact" : ""}`}
      aria-label={title}
    >
      {/* 第 1 行：核心指标 + 基准同排紧凑展示 */}
      <div className="abacus-top-row">
        <div className="abacus-inline-metrics">
          <span className="abacus-kv is-net">
            <span>实付</span>
            <strong className="mono">
              <RollingCurrency value={safeNet} />
            </strong>
          </span>
          <span className="abacus-kv is-int">
            <span>利息</span>
            <strong className="mono">
              <RollingCurrency value={safeInt} />
            </strong>
          </span>
          {setAmt2 != null && (
            <span className="abacus-kv">
              <span>到期</span>
              <strong className="mono">
                <RollingCurrency value={setAmt2} />
              </strong>
            </span>
          )}
          {yieldRate != null && Number.isFinite(Number(yieldRate)) && (
            <span className="abacus-kv">
              <span>收益</span>
              <strong className="mono">
                <RollingRate value={yieldRate} />
              </strong>
            </span>
          )}
        </div>
        <span className="abacus-basis mono">
          {basisLabel}
          {rateBp != null ? ` · ${rateBp} BP` : ""}
        </span>
      </div>

      {/* 第 2 行：单行双色资金比例微条 */}
      <div
        className="abacus-bar-inline"
        title={`首期实付占比 ${realNetPct.toFixed(2)}%，应付利息占比 ${realIntPct.toFixed(2)}%`}
      >
        <span className="abacus-pct is-net mono">
          实付 {realNetPct.toFixed(2)}%
        </span>
        <div className="abacus-bar-track">
          <div className="abacus-bar-net" style={{ width: `${visualNetPct}%` }} />
          {visualIntPct > 0 && (
            <div className="abacus-bar-int" style={{ width: `${visualIntPct}%` }} />
          )}
        </div>
        <span className="abacus-pct is-int mono">
          利息 {realIntPct.toFixed(2)}%
        </span>
      </div>

      {/* 第 3 行：利息计算公式（compact 模式为精简单行公式，弹窗模式为可悬停反向点亮输入框的公式芯片） */}
      {formulaTokens.length >= 2 && (
        compact ? (
          <div className="abacus-formula is-compact mono">
            <span className="abacus-op">公式：</span>
            <span>
              ¥{formatAmount(principalAmount)} ×{" "}
              {rateValid ? `${(rateNum * 100).toFixed(2)}%` : "-"} × {days}天 ÷{" "}
              {yearDays} = <b>¥{formatAmount(safeInt)}</b>
            </span>
          </div>
        ) : (
          <div className="abacus-formula" onMouseLeave={clearTargetHighlight}>
            <span className="abacus-op">PayInt =</span>
            {formulaTokens.map((tok, idx) => (
              <Fragment key={tok.key}>
                {idx > 0 && <span className="abacus-op">×</span>}
                <span
                  className={`abacus-chip${tok.targetId ? " is-linkable" : ""}`}
                  onMouseEnter={() => highlightTarget(tok.targetId)}
                  onMouseLeave={clearTargetHighlight}
                  title={tok.targetId ? `悬停高亮「${tok.tag}」输入框` : tok.tag}
                >
                  <span className="abacus-chip-tag">{tok.tag}</span>
                  <span>{tok.value}</span>
                </span>
              </Fragment>
            ))}
            <span className="abacus-op">÷ {yearDays}</span>
            {fieldTargets.secondRate && (
              <>
                <span className="abacus-op">·</span>
                <span
                  className="abacus-chip is-linkable"
                  onMouseEnter={() => highlightTarget(fieldTargets.secondRate)}
                  onMouseLeave={clearTargetHighlight}
                  title="悬停高亮「到期交易利率」输入框"
                >
                  <span className="abacus-chip-tag">到期利率</span>
                </span>
              </>
            )}
          </div>
        )
      )}
    </div>
  );
}
