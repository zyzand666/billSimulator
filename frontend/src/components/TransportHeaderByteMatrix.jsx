import { useEffect, useMemo, useState } from "react";
import {
  HEADER_LEGEND_GROUPS,
  HEADER_PALETTES,
  HEADER_SEGMENTS,
  HEADER_SEGMENT_MAP,
  analyzeTransportHeader,
  decodeHeaderSegment,
  formatHeaderByteDisplay,
} from "../utils/transportHeader";
import "../styles/byteMatrix.css";

function segCssVars(group) {
  const palette = HEADER_PALETTES[group] ?? HEADER_PALETTES.tail;
  return {
    "--seg-text": palette.text,
    "--seg-bg-soft": palette.soft,
    "--seg-bg-strong": palette.strong,
    "--seg-border": palette.border,
    "--seg-border-dim": palette.borderDim,
    "--seg-glow": palette.glow,
  };
}

/**
 * 191 字节 CPES 传输报文头交互展示区（统一嵌入所有报文详情与协议异常详情）：
 * - 默认展示「原始文本」（黑底白字现状），鼠标移入瞬间唤醒 20 位段霓虹发光与单字节 HUD；
 * - 单击任意字节可锁定当前位段并一键复制，按 Esc 释放；
 * - HUD 固定两行槽位且位于报文头下方，悬停时零垂直/水平布局抖动，杜绝行间重叠串选；
 * - 支持一键切换「位段结构」20 位段语义卡片，并内置零后端长度与 SHA-256 验算胶囊。
 */
export function TransportHeaderByteMatrix({
  title = "191 字节报文头",
  rawHeader,
  rawXml,
  errorCode = null,
  recordedBodyLength = null,
  recordedBodySha256 = null,
  resetKey = null,
  copyText,
  copySuccessMessage = "191 字节报文头已复制",
}) {
  const [view, setView] = useState("raw");
  const [engaged, setEngaged] = useState(false);
  const [hoverSegKey, setHoverSegKey] = useState(null);
  const [hoverByteIdx, setHoverByteIdx] = useState(null);
  const [pinnedSegKey, setPinnedSegKey] = useState(null);
  const [pinnedByteIdx, setPinnedByteIdx] = useState(null);

  useEffect(() => {
    setView("raw");
    setEngaged(false);
    setHoverSegKey(null);
    setHoverByteIdx(null);
    setPinnedSegKey(null);
    setPinnedByteIdx(null);
  }, [resetKey]);

  useEffect(() => {
    if (!pinnedSegKey) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        setPinnedSegKey(null);
        setPinnedByteIdx(null);
        setEngaged(false);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [pinnedSegKey]);

  const analysis = useMemo(
    () =>
      analyzeTransportHeader(rawHeader, rawXml, {
        errorCode,
        recordedBodyLength,
        recordedBodySha256,
      }),
    [rawHeader, rawXml, errorCode, recordedBodyLength, recordedBodySha256],
  );

  const hasHeader = Boolean(
    rawHeader && typeof rawHeader === "string" && rawHeader.length > 0,
  );
  const activeSegKey = pinnedSegKey || hoverSegKey;
  const activeByteIdx = pinnedSegKey ? pinnedByteIdx : hoverByteIdx;
  const activeSeg = activeSegKey ? HEADER_SEGMENT_MAP[activeSegKey] : null;
  const activeGroup = activeSeg?.group ?? null;

  const healthPills = useMemo(() => {
    if (!hasHeader) return [];
    const pills = [
      {
        key: "total",
        ok: analysis.totalOk,
        text: analysis.totalOk
          ? "✓ 总长 191 / 191 B"
          : `✕ 截断 ${analysis.headerLength} / 191 B`,
        segKey: "EndFlag",
      },
      {
        key: "anchor",
        ok: analysis.beginOk && analysis.endOk,
        text:
          analysis.beginOk && analysis.endOk
            ? "✓ 锚点 {H: · }\\r\\n"
            : `✕ 锚点异常（起:${analysis.beginOk ? "OK" : "错"} 止:${analysis.endOk ? "OK" : "错"}）`,
        segKey: !analysis.beginOk ? "BeginFlag" : "EndFlag",
      },
    ];
    if (analysis.hasLenCheck || errorCode === "BODY_LENGTH_MISMATCH") {
      pills.push({
        key: "len",
        ok: analysis.lenOk,
        text: analysis.lenOk
          ? `✓ 正文长度 ${analysis.effectiveBodyLen.toLocaleString()} B 一致`
          : `✕ 长度不符（声明 ${analysis.declaredLen ?? "-"} B ≠ 实际 ${analysis.effectiveBodyLen ?? "-"} B）`,
        segKey: "BodyLength",
      });
    }
    if (analysis.hasShaCheck || errorCode === "BODY_CHECKSUM_MISMATCH") {
      pills.push({
        key: "sha",
        ok: analysis.shaOk,
        text: analysis.shaOk ? "✓ SHA-256 逐位验算通过" : "✕ SHA-256 摘要不匹配",
        segKey: "BodyChksum",
      });
    }
    if (analysis.hasBom || errorCode === "XML_BOM_INVALID") {
      pills.push({
        key: "bom",
        ok: false,
        text: "✕ 正文首字节含 UTF-8 BOM (EF BB BF)",
        segKey: "BodyChksum",
      });
    } else if (
      analysis.hasLeadingWs ||
      errorCode === "XML_LEADING_WHITESPACE_INVALID"
    ) {
      pills.push({
        key: "ws",
        ok: false,
        text: "✕ 正文声明前含非法空白",
        segKey: "BodyLength",
      });
    }
    return pills;
  }, [hasHeader, analysis, errorCode]);

  const handleTogglePin = (segKey, byteIdx) => {
    if (pinnedSegKey === segKey && pinnedByteIdx === byteIdx) {
      setPinnedSegKey(null);
      setPinnedByteIdx(null);
    } else {
      setEngaged(true);
      setPinnedSegKey(segKey);
      setPinnedByteIdx(byteIdx);
    }
  };

  const handleSwitchView = (nextView) => {
    setView(nextView);
    setHoverSegKey(null);
    setHoverByteIdx(null);
    if (!pinnedSegKey) {
      setEngaged(false);
    }
  };

  const renderHud = () => {
    if (!activeSeg) {
      return (
        <div className="cpes-hdr-hud">
          <div className="cpes-hdr-hud-idle">
            <span className="cpes-hdr-hud-dot" aria-hidden="true" />
            <span>
              默认黑底白字原始文本 · 鼠标移入下方报文头唤醒 20 位段透视，单击锁定复制
            </span>
          </div>
        </div>
      );
    }
    const palette = HEADER_PALETTES[activeSeg.group] ?? HEADER_PALETTES.tail;
    const rawSlice = analysis.header.slice(activeSeg.start, activeSeg.end + 1);
    const decoded = decodeHeaderSegment(activeSeg, rawSlice);
    const isFault = analysis.faultSegments.has(activeSeg.key);
    const byteDisp =
      activeByteIdx != null
        ? formatHeaderByteDisplay(analysis.header[activeByteIdx])
        : null;

    return (
      <div
        className="cpes-hdr-hud is-live"
        style={{
          "--hud-border": isFault ? "rgba(251, 113, 133, 0.85)" : palette.border,
          "--hud-glow": isFault ? "rgba(244, 63, 94, 0.45)" : palette.glow,
        }}
      >
        <div className="cpes-hdr-hud-row">
          <div className="cpes-hdr-hud-left">
            <span
              className="cpes-hdr-hud-badge"
              style={{
                background: isFault ? "rgba(244, 63, 94, 0.28)" : palette.strong,
                borderColor: isFault ? "#fb7185" : palette.border,
              }}
            >
              <span>{activeSeg.label}</span>
              <small className="mono">{activeSeg.en}</small>
            </span>
            <span className="cpes-hdr-hud-offset mono">
              [{activeSeg.start}..{activeSeg.end}] ·{" "}
              {activeSeg.end - activeSeg.start + 1} B
            </span>
            <span className="cpes-hdr-hud-rule" title={activeSeg.rule}>
              {activeSeg.rule}
            </span>
          </div>
          {isFault && <span className="cpes-hdr-hud-fault">⚠ 校验异常位段</span>}
        </div>
        <div className="cpes-hdr-hud-row">
          <span className="cpes-hdr-hud-val mono" title={decoded}>
            值：{decoded}
          </span>
          <div className="cpes-hdr-hud-right">
            {activeByteIdx != null && byteDisp && (
              <span className="cpes-hdr-hud-byte mono">
                #{activeByteIdx} (0x
                {activeByteIdx.toString(16).toUpperCase().padStart(2, "0")}) · &apos;
                {byteDisp.ascii}&apos; · 0x{byteDisp.hex}
              </span>
            )}
            {pinnedSegKey && copyText && (
              <button
                type="button"
                className="cpes-hdr-hud-btn is-copy"
                onClick={() =>
                  copyText(
                    rawSlice.trim() || rawSlice,
                    `已复制 ${activeSeg.label}（${activeSeg.en}）`,
                  )
                }
              >
                复制位段
              </button>
            )}
            {pinnedSegKey && (
              <button
                type="button"
                className="cpes-hdr-hud-btn is-unpin"
                onClick={() => {
                  setPinnedSegKey(null);
                  setPinnedByteIdx(null);
                  setEngaged(false);
                }}
              >
                取消锁定
              </button>
            )}
          </div>
        </div>
      </div>
    );
  };

  const renderRawView = () => {
    const isEngaged = Boolean(engaged || activeSegKey);
    return (
      <div
        className={`cpes-raw-terminal${isEngaged ? " is-engaged" : ""}`}
        onMouseEnter={() => setEngaged(true)}
        onMouseLeave={() => {
          setHoverSegKey(null);
          setHoverByteIdx(null);
          if (!pinnedSegKey) {
            setEngaged(false);
          }
        }}
      >
        <div className="cpes-raw-topbar">
          <span>
            191 字节报文头 · 0x00–0xBE ({analysis.headerLength}/191 B)
          </span>
          <span
            className={`cpes-raw-status${
              pinnedSegKey ? " is-pinned" : isEngaged ? " is-live" : ""
            }`}
          >
            {pinnedSegKey
              ? "● 已锁定检视 · 按 Esc 释放"
              : isEngaged
                ? "✦ 位段透视已激活"
                : "悬停任意字节激活位段透视"}
          </span>
        </div>
        <div className="cpes-raw-body">
          {HEADER_SEGMENTS.map((seg) => {
            const isFault = analysis.faultSegments.has(seg.key);
            const isSegActive = activeSegKey === seg.key;
            const chars = [];
            for (let idx = seg.start; idx <= seg.end; idx += 1) {
              const ch = analysis.header[idx];
              const isHoverByte = activeByteIdx === idx;
              let content;
              if (ch === undefined) {
                content = <span className="cpes-raw-missing">∅</span>;
              } else if (ch === " ") {
                content = <span className="cpes-sp-cell"> </span>;
              } else if (ch === "\r") {
                content = <span className="cpes-ctrl-chip">CR</span>;
              } else if (ch === "\n") {
                content = <span className="cpes-ctrl-chip">LF</span>;
              } else {
                content = ch;
              }
              chars.push(
                <span
                  key={idx}
                  className={`cpes-raw-char${isHoverByte ? " is-hover-byte" : ""}`}
                  onMouseEnter={() => {
                    setEngaged(true);
                    setHoverSegKey(seg.key);
                    setHoverByteIdx(idx);
                  }}
                  onClick={() => handleTogglePin(seg.key, idx)}
                >
                  {content}
                </span>,
              );
            }
            return (
              <span
                key={seg.key}
                className={`cpes-raw-seg${isSegActive ? " is-active" : ""}${
                  isFault ? " is-fault" : ""
                }`}
                style={segCssVars(seg.group)}
              >
                {chars}
              </span>
            );
          })}
        </div>
      </div>
    );
  };

  const renderParsedView = () => (
    <div className="cpes-parsed-grid">
      {HEADER_SEGMENTS.map((seg) => {
        const palette = HEADER_PALETTES[seg.group] ?? HEADER_PALETTES.tail;
        const rawSlice = analysis.header.slice(seg.start, seg.end + 1);
        const decoded = decodeHeaderSegment(seg, rawSlice);
        const isFault = analysis.faultSegments.has(seg.key);
        const isWide = seg.key === "BodyChksum";
        return (
          <div
            key={seg.key}
            className={`cpes-parsed-card${isWide ? " is-wide" : ""}${
              isFault ? " is-fault" : ""
            }`}
            title={`${seg.en} · ${seg.rule}`}
          >
            <div className="cpes-parsed-head">
              <span className="cpes-parsed-label">
                <span
                  className="cpes-parsed-dot"
                  style={{ background: isFault ? "#fb7185" : palette.color }}
                />
                <span>{seg.label}</span>
              </span>
              <span className="cpes-parsed-pos mono">
                [{seg.start}..{seg.end}]
              </span>
            </div>
            <div className="cpes-parsed-val mono">{decoded}</div>
          </div>
        );
      })}
    </div>
  );

  return (
    <>
      <div className="detail-section-title">
        <h3>{title}</h3>
        <div className="operation-group">
          {hasHeader && (
            <div className="cpes-hdr-tabs" role="tablist" aria-label="191 字节报文头视图">
              <button
                type="button"
                role="tab"
                aria-selected={view === "raw"}
                className={`cpes-hdr-tab${view === "raw" ? " is-active" : ""}`}
                onClick={() => handleSwitchView("raw")}
              >
                原始文本
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={view === "parsed"}
                className={`cpes-hdr-tab${view === "parsed" ? " is-active" : ""}`}
                onClick={() => handleSwitchView("parsed")}
              >
                位段结构
              </button>
            </div>
          )}
          <button
            type="button"
            className="ghost"
            disabled={!hasHeader}
            onClick={() => copyText?.(rawHeader, copySuccessMessage)}
          >
            复制报文头
          </button>
        </div>
      </div>

      {!hasHeader ? (
        <pre>无报文头</pre>
      ) : (
        <div className="cpes-hdr-wrap">
          {healthPills.length > 0 && (
            <div className="cpes-hdr-health">
              {healthPills.map((pill) => (
                <button
                  key={pill.key}
                  type="button"
                  className={`cpes-hdr-pill ${pill.ok ? "is-ok" : "is-err"}`}
                  onMouseEnter={() => {
                    setEngaged(true);
                    setHoverSegKey(pill.segKey);
                    setHoverByteIdx(HEADER_SEGMENT_MAP[pill.segKey]?.start ?? null);
                  }}
                  onMouseLeave={() => {
                    setHoverSegKey(null);
                    setHoverByteIdx(null);
                    if (!pinnedSegKey) setEngaged(false);
                  }}
                  onClick={() =>
                    handleTogglePin(
                      pill.segKey,
                      HEADER_SEGMENT_MAP[pill.segKey]?.start ?? 0,
                    )
                  }
                >
                  {pill.text}
                </button>
              ))}
            </div>
          )}

          {view === "raw" && renderHud()}
          {view === "raw" && renderRawView()}
          {view === "parsed" && renderParsedView()}

          {view === "raw" && (
            <div className="cpes-hdr-legend">
              <span className="cpes-hdr-legend-title">位段图例：</span>
              {HEADER_LEGEND_GROUPS.map((item) => (
                <button
                  key={item.group}
                  type="button"
                  className={`cpes-legend-pill${
                    activeGroup === item.group ? " is-active" : ""
                  }`}
                  style={{ "--pill-color": item.palette.color }}
                  onMouseEnter={() => {
                    setEngaged(true);
                    setHoverSegKey(item.firstSegKey);
                    setHoverByteIdx(item.firstByteIdx);
                  }}
                  onMouseLeave={() => {
                    setHoverSegKey(null);
                    setHoverByteIdx(null);
                    if (!pinnedSegKey) setEngaged(false);
                  }}
                  onClick={() =>
                    handleTogglePin(item.firstSegKey, item.firstByteIdx)
                  }
                >
                  <span
                    className="cpes-legend-dot"
                    style={{ background: item.palette.color }}
                  />
                  <span>{item.palette.name}</span>
                </button>
              ))}
            </div>
          )}
        </div>
      )}
    </>
  );
}
