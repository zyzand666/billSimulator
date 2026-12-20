import { memo, useDeferredValue, useEffect, useMemo, useRef, useState } from "react";
import {
  AUTO_FOLD_TAGS,
  interpretXmlSemantic,
} from "../constants/cpesXmlSemantics";
import { canInspectCryptoTag } from "../utils/cryptoAsn1Xray";
import { formatXmlForDisplay } from "../utils/formatters";
import { CryptoSignatureXRayModal } from "./CryptoSignatureXRay";
import "../styles/xmlLens.css";

const LONG_BLOB_THRESHOLD = 96;

/**
 * 将格式化 XML 按行解析为带起止匹配行号的轻量树，用于容器折叠、超长签章折叠与悬停语义透视。
 */
function parseXmlLines(formattedXml) {
  if (!formattedXml) return { lines: [], foldRanges: new Map(), hasFoldableBlobs: false };
  const rawLines = formattedXml.split("\n");
  const lines = [];
  const openStack = [];
  const foldRanges = new Map();
  let hasFoldableBlobs = false;

  rawLines.forEach((rawLine, index) => {
    const indentMatch = rawLine.match(/^(\s*)/);
    const indent = indentMatch ? indentMatch[1] : "";
    const trimmed = rawLine.slice(indent.length);
    const parentPath = openStack
      .slice(-3)
      .map((item) => item.tag.replace(/^.*:/, ""))
      .join(" › ");

    // 1. XML 声明行
    if (trimmed.startsWith("<?")) {
      lines.push({ index, indent, kind: "decl", raw: trimmed, parentPath });
      return;
    }

    // 2. 单行叶节点：<Tag attr="x">value</Tag>
    const leafMatch = trimmed.match(
      /^<([A-Za-z0-9_.:-]+)([^>]*)>([^<]*)<\/\1>$/,
    );
    if (leafMatch) {
      const [, tag, attrs, value] = leafMatch;
      const cleanTag = tag.replace(/^.*:/, "");
      const isLongBlob =
        (AUTO_FOLD_TAGS.has(cleanTag) && value.length > 40) ||
        value.length > LONG_BLOB_THRESHOLD;
      if (isLongBlob) hasFoldableBlobs = true;
      lines.push({
        index,
        indent,
        kind: "leaf",
        tag,
        attrs,
        value,
        isLongBlob,
        parentPath,
      });
      return;
    }

    // 3. 自闭合节点：<Tag .../>
    const selfCloseMatch = trimmed.match(/^<([A-Za-z0-9_.:-]+)([^>]*)\/>$/);
    if (selfCloseMatch) {
      const [, tag, attrs] = selfCloseMatch;
      lines.push({ index, indent, kind: "self", tag, attrs, parentPath });
      return;
    }

    // 4. 容器结束标签：</Tag>
    const closeMatch = trimmed.match(/^<\/([A-Za-z0-9_.:-]+)>$/);
    if (closeMatch) {
      const tag = closeMatch[1];
      let closeParentPath = parentPath;
      for (let s = openStack.length - 1; s >= 0; s -= 1) {
        if (openStack[s].tag === tag) {
          const opened = openStack.splice(s, 1)[0];
          closeParentPath = openStack
            .slice(-3)
            .map((item) => item.tag.replace(/^.*:/, ""))
            .join(" › ");
          if (index > opened.index + 1) {
            foldRanges.set(opened.index, index);
          }
          break;
        }
      }
      lines.push({
        index,
        indent,
        kind: "close",
        tag,
        parentPath: closeParentPath,
      });
      return;
    }

    // 5. 容器开始标签：<Tag ...>
    const openMatch = trimmed.match(/^<([A-Za-z0-9_.:-]+)([^>]*)>$/);
    if (openMatch) {
      const [, tag, attrs] = openMatch;
      openStack.push({ tag, index });
      lines.push({ index, indent, kind: "open", tag, attrs, parentPath });
      return;
    }

    // 6. 其他文本/注释行
    lines.push({ index, indent, kind: "text", raw: trimmed, parentPath });
  });

  return { lines, foldRanges, hasFoldableBlobs };
}

function renderAttrs(attrText) {
  if (!attrText) return null;
  const parts = [];
  const regex = /(\s+)([A-Za-z0-9_.:-]+)(=")([^"]*)(")/g;
  let last = 0;
  let m;
  let k = 0;
  while ((m = regex.exec(attrText)) !== null) {
    if (m.index > last) {
      parts.push(attrText.slice(last, m.index));
    }
    parts.push(
      <span key={k++}>
        {m[1]}
        <span className="xml-tok-attr">{m[2]}</span>
        <span className="xml-tok-punc">{m[3]}</span>
        <span className="xml-tok-attr-val">{m[4]}</span>
        <span className="xml-tok-punc">{m[5]}</span>
      </span>,
    );
    last = regex.lastIndex;
  }
  if (last < attrText.length) {
    parts.push(attrText.slice(last));
  }
  return parts;
}

function highlightKeyword(text, lowerKey, matchCounterRef, activeMatch) {
  if (!lowerKey || !text) return text;
  const lower = text.toLowerCase();
  let cursor = 0;
  let idx = lower.indexOf(lowerKey, cursor);
  if (idx === -1) return text;
  const out = [];
  let partKey = 0;
  while (idx !== -1 && matchCounterRef.count < 300) {
    if (idx > cursor) {
      out.push(text.slice(cursor, idx));
    }
    const currentIdx = matchCounterRef.count;
    matchCounterRef.count += 1;
    out.push(
      <mark
        key={`m-${partKey++}`}
        data-xml-match={currentIdx}
        className={
          currentIdx === activeMatch ? "xml-mark is-active" : "xml-mark"
        }
      >
        {text.slice(idx, idx + lowerKey.length)}
      </mark>,
    );
    cursor = idx + lowerKey.length;
    idx = lower.indexOf(lowerKey, cursor);
  }
  if (cursor < text.length) {
    out.push(text.slice(cursor));
  }
  return out;
}

/**
 * 格式化 XML 静默语义透视预览器：
 * - 支持关键字检索与高亮跳转（如 PrcCd、StlRlt、CdAmt）；
 * - 静默暗夜语法轻着色 + 顶部 40px 固定高度 CPES 语义透视 HUD（零抖动）；
 * - 支持超长签章/附件（PtcptSgntr / CdesSgntr / Cert / FileCntt）自动折叠与容器块折叠。
 */
export const XmlPreview = memo(function XmlPreview({
  xml,
  className = "",
  emptyText = "无 XML 内容",
  searchable = true,
}) {
  const [query, setQuery] = useState("");
  const deferredQuery = useDeferredValue(query);
  const [activeMatch, setActiveMatch] = useState(0);
  const [foldedBlocks, setFoldedBlocks] = useState(() => new Set());
  const [expandedBlobs, setExpandedBlobs] = useState(() => new Set());
  const [allBlobsExpanded, setAllBlobsExpanded] = useState(false);
  const [hoverInfo, setHoverInfo] = useState(null);
  const [pinnedInfo, setPinnedInfo] = useState(null);
  const [xrayTarget, setXrayTarget] = useState(null);
  const preRef = useRef(null);

  const formattedXml = useMemo(() => formatXmlForDisplay(xml), [xml]);
  const parsed = useMemo(() => parseXmlLines(formattedXml), [formattedXml]);
  const firstCryptoTag = useMemo(() => {
    for (const line of parsed.lines) {
      if (line.kind !== "leaf") continue;
      const cleanTag = line.tag.replace(/^.*:/, "");
      if (canInspectCryptoTag(cleanTag, line.value)) {
        return { tagName: cleanTag, value: line.value };
      }
    }
    return null;
  }, [parsed.lines]);

  useEffect(() => {
    setActiveMatch(0);
    setFoldedBlocks(new Set());
    setExpandedBlobs(new Set());
    setAllBlobsExpanded(false);
    setHoverInfo(null);
    setPinnedInfo(null);
    setXrayTarget(null);
  }, [formattedXml]);

  useEffect(() => {
    if (!pinnedInfo) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        setPinnedInfo(null);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [pinnedInfo]);

  const activeInfo = pinnedInfo || hoverInfo;

  const lowerKey = deferredQuery.trim().toLowerCase();

  // 计算搜索命中总数（搜索时自动忽略折叠隐藏的文本，保证命中计数与 DOM 一致）
  const { visibleLines, totalMatches } = useMemo(() => {
    const out = [];
    let i = 0;
    while (i < parsed.lines.length) {
      const line = parsed.lines[i];
      const foldEnd = parsed.foldRanges.get(line.index);
      const isFolded = !lowerKey && foldEnd != null && foldedBlocks.has(line.index);
      out.push({ line, foldEnd, isFolded });
      if (isFolded) {
        i = foldEnd + 1;
      } else {
        i += 1;
      }
    }

    let matches = 0;
    if (lowerKey) {
      out.forEach(({ line }) => {
        const lineText =
          line.kind === "leaf"
            ? `<${line.tag}${line.attrs}>${line.value}</${line.tag}>`
            : line.kind === "open"
              ? `<${line.tag}${line.attrs}>`
              : line.kind === "self"
                ? `<${line.tag}${line.attrs}/>`
                : line.kind === "close"
                  ? `</${line.tag}>`
                  : line.raw || "";
        const lower = lineText.toLowerCase();
        let pos = lower.indexOf(lowerKey);
        while (pos !== -1 && matches < 300) {
          matches += 1;
          pos = lower.indexOf(lowerKey, pos + lowerKey.length);
        }
      });
    }
    return { visibleLines: out, totalMatches: matches };
  }, [parsed, foldedBlocks, lowerKey]);

  const scrollToMatch = (nextIndex) => {
    if (totalMatches <= 0) return;
    const normalized = ((nextIndex % totalMatches) + totalMatches) % totalMatches;
    setActiveMatch(normalized);
    window.requestAnimationFrame(() => {
      const target = preRef.current?.querySelector(
        `mark[data-xml-match="${normalized}"]`,
      );
      target?.scrollIntoView({ block: "center", behavior: "smooth" });
    });
  };

  const toggleBlockFold = (lineIndex) => {
    setFoldedBlocks((prev) => {
      const next = new Set(prev);
      if (next.has(lineIndex)) next.delete(lineIndex);
      else next.add(lineIndex);
      return next;
    });
  };

  const toggleBlobLine = (lineIndex) => {
    setExpandedBlobs((prev) => {
      const next = new Set(prev);
      if (next.has(lineIndex)) next.delete(lineIndex);
      else next.add(lineIndex);
      return next;
    });
  };

  const toggleAllBlobs = () => {
    if (allBlobsExpanded) {
      setAllBlobsExpanded(false);
      setExpandedBlobs(new Set());
    } else {
      setAllBlobsExpanded(true);
    }
  };

  if (!formattedXml) {
    return <pre className={className}>{emptyText}</pre>;
  }

  const matchCounterRef = { count: 0 };

  return (
    <div className="xml-preview-box">
      {searchable && formattedXml.length > 80 && (
        <div className="xml-search-bar">
          <input
            type="search"
            value={query}
            placeholder="检索 XML 节点或字段值（如 PrcCd / CdAmt / StlRlt）"
            aria-label="检索 XML 内容"
            onChange={(event) => {
              setQuery(event.target.value);
              setActiveMatch(0);
            }}
            onKeyDown={(event) => {
              if (event.key === "Enter" && totalMatches > 0) {
                event.preventDefault();
                scrollToMatch(activeMatch + (event.shiftKey ? -1 : 1));
              }
            }}
          />
          {query.trim() && (
            <div className="xml-search-nav">
              <span className={totalMatches > 0 ? "has-match" : "no-match"}>
                {totalMatches > 0
                  ? `${Math.min(activeMatch + 1, totalMatches)} / ${totalMatches}`
                  : "0 匹配"}
              </span>
              {totalMatches > 1 && (
                <>
                  <button
                    type="button"
                    className="ghost"
                    onClick={() => scrollToMatch(activeMatch - 1)}
                  >
                    上一个
                  </button>
                  <button
                    type="button"
                    className="ghost"
                    onClick={() => scrollToMatch(activeMatch + 1)}
                  >
                    下一个
                  </button>
                </>
              )}
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  setQuery("");
                  setActiveMatch(0);
                }}
              >
                清除
              </button>
            </div>
          )}
        </div>
      )}

      {/* 顶部独立工具条（固定高度，按钮变化不引起下方抖动） */}
      <div className="xml-lens-toolbar">
        <div className="xml-lens-toolbar-left">
          <span
            className={`xml-lens-dot${pinnedInfo ? " is-pinned" : ""}`}
            aria-hidden="true"
          />
          <span className="xml-lens-toolbar-title">
            {pinnedInfo ? "XML 语义透视 · 已锁定" : "XML 语义透视"}
          </span>
        </div>
        <div className="xml-lens-actions">
          {pinnedInfo && (
            <button
              type="button"
              className="xml-lens-toggle is-pin-clear"
              onClick={() => setPinnedInfo(null)}
            >
              解锁 (Esc)
            </button>
          )}
          {firstCryptoTag && (
            <button
              type="button"
              className="xml-lens-toggle"
              onClick={() => setXrayTarget(firstCryptoTag)}
              title={`打开 <${firstCryptoTag.tagName}> ASN.1 / SM2 X 光解剖台`}
            >
              签章 X 光
            </button>
          )}
          {parsed.hasFoldableBlobs && (
            <button
              type="button"
              className="xml-lens-toggle"
              onClick={toggleAllBlobs}
            >
              {allBlobsExpanded ? "折叠签章" : "展开签章"}
            </button>
          )}
          {foldedBlocks.size > 0 && (
            <button
              type="button"
              className="xml-lens-toggle"
              onClick={() => setFoldedBlocks(new Set())}
            >
              展开全部节点
            </button>
          )}
        </div>
      </div>

      {/* 正常文档流自适应高度 HUD（按容器宽度自动匹配固定槽位高度：0px 抖动、0px 遮挡、多行完整展示） */}
      <div
        className={`xml-lens-hud${activeInfo ? " is-live" : ""}${
          pinnedInfo ? " is-pinned" : ""
        }`}
      >
        {!activeInfo ? (
          <div className="xml-lens-hud-idle-wrap">
            <div className="xml-lens-idle">
              悬停下方任意 XML 标签或码值，完整展示 CPES 中文释义、9 位处理码拆解与金额大写
            </div>
            <div className="xml-lens-idle-sub">
              单击任意字段可锁定显示内容 · 点击行号旁 ▾ 可折叠任意父节点
            </div>
          </div>
        ) : (
          <div className="xml-lens-hud-live-wrap">
            <div className="xml-lens-hud-head">
              <span className="xml-lens-tag-pill">
                <span>{activeInfo.zh}</span>
                <small className="mono">&lt;{activeInfo.tag}&gt;</small>
              </span>
              {activeInfo.path && (
                <span className="xml-lens-path mono" title={activeInfo.path}>
                  {activeInfo.path}
                </span>
              )}
            </div>
            {activeInfo.valueHint && (
              <div className="xml-lens-val mono">{activeInfo.valueHint}</div>
            )}
            {activeInfo.desc && (
              <div className="xml-lens-desc">{activeInfo.desc}</div>
            )}
          </div>
        )}
      </div>

      <div
        ref={preRef}
        className={`xml-lens-pre ${className}`}
        onMouseLeave={() => setHoverInfo(null)}
      >
        {visibleLines.map(({ line, foldEnd, isFolded }) => {
          const canFold = !lowerKey && foldEnd != null;
          const onTagHover = (tag, val = "") => {
            setHoverInfo(interpretXmlSemantic(tag, val, line.parentPath));
          };
          const onTagPin = (tag, val = "") => {
            const info = interpretXmlSemantic(tag, val, line.parentPath);
            setPinnedInfo((prev) =>
              prev && prev.tag === info.tag && prev.valueHint === info.valueHint && prev.path === info.path
                ? null
                : info,
            );
          };

          let bodyNode = null;
          if (line.kind === "decl") {
            bodyNode = (
              <span className="xml-tok-decl">
                {highlightKeyword(line.raw, lowerKey, matchCounterRef, activeMatch)}
              </span>
            );
          } else if (line.kind === "leaf") {
            const semantic = interpretXmlSemantic(line.tag, line.value);
            const blobIsExpanded =
              Boolean(lowerKey) ||
              allBlobsExpanded ||
              expandedBlobs.has(line.index);
            const showFoldedBlob = line.isLongBlob && !blobIsExpanded;
            const cleanTag = line.tag.replace(/^.*:/, "");
            const isSigTag = AUTO_FOLD_TAGS.has(cleanTag);
            const canXray = canInspectCryptoTag(cleanTag, line.value);

            bodyNode = (
              <>
                <span className="xml-tok-punc">&lt;</span>
                <span
                  className="xml-tok-tag"
                  onMouseEnter={() => onTagHover(line.tag, line.value)}
                  onClick={() => onTagPin(line.tag, line.value)}
                >
                  {highlightKeyword(line.tag, lowerKey, matchCounterRef, activeMatch)}
                </span>
                {renderAttrs(line.attrs)}
                <span className="xml-tok-punc">&gt;</span>
                {showFoldedBlob ? (
                  <>
                    <button
                      type="button"
                      className="xml-sig-pill"
                      onMouseEnter={() => onTagHover(line.tag, line.value)}
                      onClick={() => toggleBlobLine(line.index)}
                      title="点击展开完整内容"
                    >
                      <span>
                        {isSigTag ? "签章/证书" : "超长字段"} ·{" "}
                        {line.value.length.toLocaleString()} 字符（展开）
                      </span>
                    </button>
                    {canXray && (
                      <button
                        type="button"
                        className="xml-xray-pill"
                        onMouseEnter={() => onTagHover(line.tag, line.value)}
                        onClick={() =>
                          setXrayTarget({ tagName: cleanTag, value: line.value })
                        }
                        title="打开 ASN.1 TLV 与国密 SM2/SM3 X 光解剖台"
                      >
                        X 光解剖
                      </button>
                    )}
                  </>
                ) : (
                  <>
                    <span
                      className={`xml-tok-val${
                        semantic.valueHint ? " is-semantic" : ""
                      }`}
                      onMouseEnter={() => onTagHover(line.tag, line.value)}
                      onClick={() => onTagPin(line.tag, line.value)}
                    >
                      {highlightKeyword(
                        line.value,
                        lowerKey,
                        matchCounterRef,
                        activeMatch,
                      )}
                    </span>
                    {line.isLongBlob && !lowerKey && (
                      <button
                        type="button"
                        className="xml-sig-pill"
                        onClick={() => toggleBlobLine(line.index)}
                      >
                        收起
                      </button>
                    )}
                    {canXray && (
                      <button
                        type="button"
                        className="xml-xray-pill"
                        onClick={() =>
                          setXrayTarget({ tagName: cleanTag, value: line.value })
                        }
                        title="打开 ASN.1 TLV 与国密 SM2/SM3 X 光解剖台"
                      >
                        X 光解剖
                      </button>
                    )}
                  </>
                )}
                <span className="xml-tok-punc">&lt;/</span>
                <span
                  className="xml-tok-tag"
                  onMouseEnter={() => onTagHover(line.tag, line.value)}
                  onClick={() => onTagPin(line.tag, line.value)}
                >
                  {highlightKeyword(line.tag, lowerKey, matchCounterRef, activeMatch)}
                </span>
                <span className="xml-tok-punc">&gt;</span>
              </>
            );
          } else if (line.kind === "open") {
            bodyNode = (
              <>
                <span className="xml-tok-punc">&lt;</span>
                <span
                  className="xml-tok-tag"
                  onMouseEnter={() => onTagHover(line.tag)}
                >
                  {highlightKeyword(line.tag, lowerKey, matchCounterRef, activeMatch)}
                </span>
                {renderAttrs(line.attrs)}
                <span className="xml-tok-punc">&gt;</span>
                {isFolded && (
                  <button
                    type="button"
                    className="xml-folded-summary"
                    onClick={() => toggleBlockFold(line.index)}
                  >
                    … 已折叠 {foldEnd - line.index} 行 &lt;/{line.tag}&gt;
                  </button>
                )}
              </>
            );
          } else if (line.kind === "self") {
            bodyNode = (
              <>
                <span className="xml-tok-punc">&lt;</span>
                <span
                  className="xml-tok-tag"
                  onMouseEnter={() => onTagHover(line.tag)}
                >
                  {highlightKeyword(line.tag, lowerKey, matchCounterRef, activeMatch)}
                </span>
                {renderAttrs(line.attrs)}
                <span className="xml-tok-punc">/&gt;</span>
              </>
            );
          } else if (line.kind === "close") {
            bodyNode = (
              <>
                <span className="xml-tok-punc">&lt;/</span>
                <span
                  className="xml-tok-tag"
                  onMouseEnter={() => onTagHover(line.tag)}
                >
                  {highlightKeyword(line.tag, lowerKey, matchCounterRef, activeMatch)}
                </span>
                <span className="xml-tok-punc">&gt;</span>
              </>
            );
          } else {
            bodyNode = highlightKeyword(
              line.raw,
              lowerKey,
              matchCounterRef,
              activeMatch,
            );
          }

          return (
            <div key={line.index} className="xml-lens-line">
              <span className="xml-lens-gutter">
                {canFold ? (
                  <button
                    type="button"
                    className="xml-fold-btn"
                    aria-label={isFolded ? "展开节点" : "折叠节点"}
                    onClick={() => toggleBlockFold(line.index)}
                  >
                    {isFolded ? "▸" : "▾"}
                  </button>
                ) : (
                  <span style={{ width: 14, display: "inline-block" }} />
                )}
                <span>{line.index + 1}</span>
              </span>
              <span className="xml-lens-code">
                {line.indent}
                {bodyNode}
              </span>
            </div>
          );
        })}
      </div>

      <CryptoSignatureXRayModal
        open={Boolean(xrayTarget)}
        onClose={() => setXrayTarget(null)}
        title={`国密 SM2 / PKCS#7 X 光解剖台`}
        subtitle={
          xrayTarget
            ? `正在解剖 XML 节点 <${xrayTarget.tagName}>（基于原始未格式化报文体进行 SM3 与原文一致性验算）`
            : ""
        }
        rawValue={xrayTarget?.value || ""}
        tagName={xrayTarget?.tagName || ""}
        rawXml={xml}
      />
    </div>
  );
});
