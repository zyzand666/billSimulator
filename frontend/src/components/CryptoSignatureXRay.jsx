import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import {
  CRYPTO_INSPECTABLE_TAGS,
  XRAY_GROUP_PALETTES,
  analyzeCryptoArtifact,
  bytesToHex,
  canInspectCryptoTag,
  findDeepestNodeForByte,
} from "../utils/cryptoAsn1Xray";
import { copyTextSafe } from "../utils/clipboard";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { useBusinessDate } from "./DatePicker";
import "../styles/cryptoXray.css";

const HEX_PREVIEW_LIMIT = 4096;

function nodeCssVars(group) {
  const palette = XRAY_GROUP_PALETTES[group] ?? XRAY_GROUP_PALETTES.envelope;
  return {
    "--seg-text": palette.text,
    "--seg-soft": palette.soft,
    "--seg-strong": palette.strong,
    "--seg-border": palette.border,
    "--seg-glow": palette.glow,
  };
}

function formatOffset(n) {
  return `0x${Number(n ?? 0).toString(16).toUpperCase().padStart(4, "0")}`;
}

function asciiChar(byteVal) {
  return byteVal >= 0x20 && byteVal <= 0x7e ? String.fromCharCode(byteVal) : ".";
}

function buildAncestorIds(root, targetId, path = []) {
  if (!root || !targetId) return null;
  if (root.id === targetId) return path;
  if (root.children) {
    for (const child of root.children) {
      const found = buildAncestorIds(child, targetId, [...path, root.id]);
      if (found) return found;
    }
  }
  return null;
}

/**
 * 提取 XML 中所有可进行国密 X 光解剖的标签节点（如 PtcptSgntr / CdesSgntr / CPEPk / MbrPk / Cert）。
 */
export function extractInspectableCryptoTags(rawXml) {
  if (!rawXml || typeof rawXml !== "string") return [];
  const results = [];
  const regex = /<([A-Za-z0-9_:-]+)(?:\s[^>]*)?>([^<]+)<\/\1>/g;
  let match = regex.exec(rawXml);
  while (match !== null) {
    const rawTag = match[1];
    const cleanTag = rawTag.replace(/^.*:/, "");
    const value = match[2].trim();
    if (canInspectCryptoTag(cleanTag, value)) {
      results.push({
        key: `${cleanTag}-${results.length}`,
        tagName: cleanTag,
        value,
      });
    }
    match = regex.exec(rawXml);
  }
  return results;
}

/**
 * 国密 SM2 / PKCS#7 / X.509 ASN.1 TLV X 光解剖台核心组件。
 *
 * 支持：
 * - 视图 1（结构 + Hex 双向透视）：左侧 ASN.1 TLV 语义树与右侧 16 字节 Hex 矩阵双向实时高亮，
 *   精确区分 T(标签蓝) / L(长度紫) / V(值域语义色)，顶部两行固定高度 HUD 零抖动；
 * - 视图 2（密码学要素卡片）：证书身份、SHA-256 指纹、业务日相对有效期进度条、SM2 (X,Y) 曲线方程验算、
 *   签名分量 (r,s) 与 <MainBody> SM3 摘要核验卡片。
 */
export function CryptoSignatureXRay({
  rawValue,
  tagName = "",
  rawXml = null,
  mainBodyXml = null,
  businessDate: businessDateProp = null,
  certificateMeta = null,
  resetKey = null,
  onPinnedChange = null,
}) {
  const { businessDate: ctxBusinessDate } = useBusinessDate();
  const effectiveBusinessDate = businessDateProp || ctxBusinessDate || null;

  const analysis = useMemo(
    () =>
      analyzeCryptoArtifact(rawValue, {
        tagName,
        rawXml,
        mainBodyXml,
        businessDate: effectiveBusinessDate,
        certificateMeta,
      }),
    [rawValue, tagName, rawXml, mainBodyXml, effectiveBusinessDate, certificateMeta],
  );

  const [view, setView] = useState("split");
  const [collapsedIds, setCollapsedIds] = useState(() => new Set());
  const [hoverNodeId, setHoverNodeId] = useState(null);
  const [hoverByteIdx, setHoverByteIdx] = useState(null);
  const [pinnedNodeId, setPinnedNodeId] = useState(null);
  const [pinnedByteIdx, setPinnedByteIdx] = useState(null);
  const [showAllHex, setShowAllHex] = useState(false);
  const [copyToast, setCopyToast] = useState("");
  const hexBodyRef = useRef(null);
  const copyTimerRef = useRef(null);

  useEffect(() => {
    setView("split");
    setCollapsedIds(new Set());
    setHoverNodeId(null);
    setHoverByteIdx(null);
    setPinnedNodeId(null);
    setPinnedByteIdx(null);
    setShowAllHex(false);
    setCopyToast("");
  }, [resetKey, rawValue]);

  useEffect(() => {
    if (typeof onPinnedChange === "function") {
      onPinnedChange(Boolean(pinnedNodeId));
    }
  }, [pinnedNodeId, onPinnedChange]);

  useEffect(() => {
    if (!pinnedNodeId) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        event.stopPropagation();
        setPinnedNodeId(null);
        setPinnedByteIdx(null);
      }
    };
    window.addEventListener("keydown", onKeyDown, true);
    return () => window.removeEventListener("keydown", onKeyDown, true);
  }, [pinnedNodeId]);

  useEffect(() => () => {
    if (copyTimerRef.current) window.clearTimeout(copyTimerRef.current);
  }, []);

  const flashCopy = useCallback(async (text, label) => {
    if (!text) return;
    const ok = await copyTextSafe(text);
    setCopyToast(label);
    if (copyTimerRef.current) window.clearTimeout(copyTimerRef.current);
    copyTimerRef.current = window.setTimeout(() => setCopyToast(""), 1800);
    emitAppEvent(APP_EVENTS.NOTIFY, {
      message: ok ? label : "复制失败，请手动选择",
      tone: ok ? "success" : "error",
      variant: ok ? "pill" : "card",
    });
  }, []);

  const activeNodeId = pinnedNodeId || hoverNodeId;
  const activeByteIdx = pinnedNodeId ? pinnedByteIdx : hoverByteIdx;
  const activeNode = activeNodeId ? analysis.nodeMap?.get(activeNodeId) ?? null : null;
  const activePalette =
    XRAY_GROUP_PALETTES[activeNode?.fault ? "fault" : activeNode?.group] ??
    XRAY_GROUP_PALETTES.envelope;

  // Flatten visible tree rows honoring collapsedIds
  const visibleTreeRows = useMemo(() => {
    const out = [];
    const walk = (node) => {
      if (!node) return;
      out.push(node);
      if (node.children?.length > 0 && !collapsedIds.has(node.id)) {
        for (const child of node.children) {
          walk(child);
        }
      }
    };
    walk(analysis.root);
    return out;
  }, [analysis.root, collapsedIds]);

  const scrollHexToOffset = useCallback((byteOffset) => {
    if (!hexBodyRef.current || byteOffset == null) return;
    const rowIndex = Math.floor(byteOffset / 16);
    const rowEl = hexBodyRef.current.querySelector(`[data-hex-row="${rowIndex}"]`);
    if (rowEl) {
      rowEl.scrollIntoView({ block: "nearest", behavior: "smooth" });
    }
  }, []);

  const pinNode = useCallback(
    (nodeId, byteIdx = null, shouldScrollHex = true) => {
      if (!nodeId) return;
      const targetNode = analysis.nodeMap?.get(nodeId);
      if (!targetNode) return;
      // Auto-expand ancestors so target is visible in tree
      const ancestors = buildAncestorIds(analysis.root, nodeId);
      if (ancestors?.length) {
        setCollapsedIds((prev) => {
          let changed = false;
          const next = new Set(prev);
          for (const aid of ancestors) {
            if (next.has(aid)) {
              next.delete(aid);
              changed = true;
            }
          }
          return changed ? next : prev;
        });
      }
      if (pinnedNodeId === nodeId && byteIdx === pinnedByteIdx) {
        setPinnedNodeId(null);
        setPinnedByteIdx(null);
        return;
      }
      setPinnedNodeId(nodeId);
      setPinnedByteIdx(byteIdx);
      if (shouldScrollHex) {
        if (targetNode.start >= HEX_PREVIEW_LIMIT && !showAllHex) {
          setShowAllHex(true);
        }
        window.requestAnimationFrame(() => scrollHexToOffset(targetNode.start));
      }
    },
    [analysis.nodeMap, analysis.root, pinnedNodeId, pinnedByteIdx, scrollHexToOffset, showAllHex],
  );

  const toggleCollapse = useCallback((nodeId, event) => {
    event?.stopPropagation();
    setCollapsedIds((prev) => {
      const next = new Set(prev);
      if (next.has(nodeId)) next.delete(nodeId);
      else next.add(nodeId);
      return next;
    });
  }, []);

  const collapseDeepNodes = useCallback(() => {
    const deep = new Set();
    for (const n of analysis.flatNodes || []) {
      if (n.depth >= 3 && n.children?.length > 0) {
        deep.add(n.id);
      }
    }
    setCollapsedIds(deep);
  }, [analysis.flatNodes]);

  const hexRows = useMemo(() => {
    const bytes = analysis.bytes;
    if (!bytes || bytes.length === 0) return [];
    const limit = showAllHex ? bytes.length : Math.min(bytes.length, HEX_PREVIEW_LIMIT);
    const rows = [];
    for (let rowStart = 0; rowStart < limit; rowStart += 16) {
      const rowEnd = Math.min(rowStart + 16, limit);
      const cells = [];
      let ascii = "";
      for (let i = 0; i < 16; i += 1) {
        const idx = rowStart + i;
        if (idx < rowEnd) {
          const b = bytes[idx];
          cells.push({
            idx,
            hex: b.toString(16).toUpperCase().padStart(2, "0"),
            empty: false,
          });
          ascii += asciiChar(b);
        } else {
          cells.push({ idx, hex: "", empty: true });
          ascii += " ";
        }
      }
      rows.push({
        rowIndex: rowStart / 16,
        offsetHex: rowStart.toString(16).toUpperCase().padStart(4, "0"),
        cells,
        ascii,
      });
    }
    return rows;
  }, [analysis.bytes, showAllHex]);

  const fullHex = useMemo(
    () => (analysis.bytes?.length ? bytesToHex(analysis.bytes, true) : ""),
    [analysis.bytes],
  );

  const activeNodeSliceHex = useMemo(() => {
    if (!activeNode || !analysis.bytes?.length) return "";
    return bytesToHex(analysis.bytes.subarray(activeNode.valStart, activeNode.valEnd), true);
  }, [activeNode, analysis.bytes]);

  const renderHud = () => {
    if (!activeNode) {
      return (
        <div className="cxr-hud">
          <div className="cxr-hud-row">
            <div className="cxr-hud-left">
              <span className="cxr-hud-dot" aria-hidden="true" />
              <span className="cxr-hud-idle">
                X 光透视就绪 · 悬停左侧 ASN.1 节点或右侧 Hex 字节，双向点亮 Tag / Length / Value 切面
              </span>
            </div>
            <div className="cxr-hud-right">
              {copyToast && <span className="cxr-hud-tag">{copyToast}</span>}
            </div>
          </div>
          <div className="cxr-hud-row">
            <span className="cxr-hud-idle-sub">
              单击任意节点或字节可锁定位置并复制值域，按 Esc 释放锁定 · 点击上方验算胶囊可快速定位对应节点
            </span>
          </div>
        </div>
      );
    }

    const tLen = activeNode.tagEnd - activeNode.tagStart;
    const lLen = activeNode.lenEnd - activeNode.lenStart;
    const vLen = activeNode.valEnd - activeNode.valStart;
    const byteHex =
      activeByteIdx != null && analysis.bytes?.[activeByteIdx] != null
        ? `字节[${formatOffset(activeByteIdx)}]=0x${analysis.bytes[activeByteIdx].toString(16).toUpperCase().padStart(2, "0")}`
        : null;

    return (
      <div
        className="cxr-hud is-live"
        style={{
          "--hud-border": activePalette.border,
          "--hud-soft": activePalette.soft,
          "--hud-glow": activePalette.glow,
        }}
      >
        <div className="cxr-hud-row">
          <div className="cxr-hud-left">
            <span className="cxr-hud-pill">{activeNode.semanticLabel}</span>
            <span className="cxr-hud-tag">{activeNode.tagLabel}</span>
            <span className="cxr-hud-offset">
              {formatOffset(activeNode.start)}..{formatOffset(Math.max(activeNode.start, activeNode.end - 1))}
              {tLen > 0 || lLen > 0 ? ` · T:${tLen}B L:${lLen}B V:${vLen}B` : ` · ${vLen}B`}
            </span>
            {byteHex && <span className="cxr-hud-tag">{byteHex}</span>}
          </div>
          <div className="cxr-hud-right">
            {copyToast && <span className="cxr-hud-tag">{copyToast}</span>}
            {activeNodeSliceHex && (
              <button
                type="button"
                className="cxr-hud-btn"
                onClick={() => flashCopy(activeNodeSliceHex, "✓ 已复制值域 HEX")}
              >
                复制值域
              </button>
            )}
            {pinnedNodeId && (
              <button
                type="button"
                className="cxr-hud-btn"
                onClick={() => {
                  setPinnedNodeId(null);
                  setPinnedByteIdx(null);
                }}
              >
                解锁 (Esc)
              </button>
            )}
          </div>
        </div>
        <div className="cxr-hud-row">
          <div className="cxr-hud-left">
            <span className="cxr-hud-val" title={activeNode.decodedText || activeNodeSliceHex}>
              {activeNode.decodedText || activeNodeSliceHex || "-"}
            </span>
            {activeNode.semanticDesc && (
              <span className="cxr-hud-desc" title={activeNode.semanticDesc}>
                · {activeNode.semanticDesc}
              </span>
            )}
          </div>
        </div>
      </div>
    );
  };

  const renderSummaryCards = () => {
    const cert = analysis.leafCert;
    const certMeta = analysis.certificateMeta;
    const pubKey = analysis.publicKey;
    const sig = analysis.signature;
    const validity = analysis.validity;
    const pkcs7 = analysis.pkcs7;

    return (
      <div className="cxr-cards-grid">
        {(cert || certMeta) && (
          <article className="cxr-card">
            <div className="cxr-card-head">
              <h4 className="cxr-card-title">X.509 数字证书主体与有效期</h4>
              {(cert?.fingerprintSha256 || certMeta?.fingerprint) && (
                <button
                  type="button"
                  className="cxr-action-btn"
                  onClick={() =>
                    flashCopy(
                      cert?.fingerprintSha256 || certMeta?.fingerprint,
                      "✓ 已复制 SHA-256 指纹",
                    )
                  }
                >
                  复制指纹
                </button>
              )}
            </div>
            {validity && (
              <div className="cxr-validity-box">
                <div className="cxr-validity-top">
                  <strong style={{ color: validity.ok ? "#047857" : "#be123c" }}>
                    {validity.ok ? "✓ " : "✕ "}
                    {validity.statusText}
                  </strong>
                  <span style={{ color: "#5b7088", fontSize: 11 }}>
                    基准：{validity.refLabel}（已走 {validity.percent}%）
                  </span>
                </div>
                <div className="cxr-validity-track">
                  <div
                    className={`cxr-validity-fill${validity.ok ? "" : " is-warn"}`}
                    style={{ width: `${validity.percent}%` }}
                  />
                </div>
                <div className="cxr-validity-dates">
                  <span>生效 {validity.fromDisplay}</span>
                  <span>失效 {validity.toDisplay}</span>
                </div>
              </div>
            )}
            <dl className="cxr-card-dl">
              <div className="cxr-card-field">
                <dt>证书主题 (Subject)</dt>
                <dd className="mono">{cert?.subject || certMeta?.subject || "-"}</dd>
              </div>
              <div className="cxr-card-field">
                <dt>颁发者 (Issuer)</dt>
                <dd className="mono">
                  {cert?.issuer || certMeta?.issuer || "-"}
                  {cert?.isSelfSigned ? "（自签名）" : ""}
                </dd>
              </div>
              <div className="cxr-card-field">
                <dt>序列号 (Serial)</dt>
                <dd className="mono">{cert?.serialHex || certMeta?.serialNumber || "-"}</dd>
              </div>
              <div className="cxr-card-field">
                <dt>签名算法</dt>
                <dd>{cert?.signatureAlgorithmLabel || certMeta?.signatureAlgorithm || "-"}</dd>
              </div>
              {(cert?.fingerprintSha256 || certMeta?.fingerprint) && (
                <div className="cxr-card-field">
                  <dt>证书 DER 指纹 (SHA-256)</dt>
                  <dd className="cxr-code-block">
                    {cert?.fingerprintSha256 || certMeta?.fingerprint}
                  </dd>
                </div>
              )}
            </dl>
          </article>
        )}

        {pubKey && (
          <article className="cxr-card">
            <div className="cxr-card-head">
              <h4 className="cxr-card-title">SM2 椭圆曲线公钥 (sm2p256v1)</h4>
              <button
                type="button"
                className="cxr-action-btn"
                onClick={() => flashCopy(pubKey.uncompressedHex, "✓ 已复制 04‖X‖Y 公钥点")}
              >
                复制 04‖X‖Y
              </button>
            </div>
            <dl className="cxr-card-dl">
              <div className="cxr-card-field">
                <dt>曲线方程验算 y² ≡ x³ + ax + b (mod p)</dt>
                <dd style={{ color: pubKey.curveValid ? "#047857" : "#be123c", fontWeight: 600 }}>
                  {pubKey.curveValid
                    ? "✓ 通过 · 点 (X, Y) 精确落于 GM/T 0003 sm2p256v1 素域曲线上"
                    : "✕ 失败 · 点坐标不满足 sm2p256v1 曲线方程"}
                </dd>
              </div>
              {pubKey.encodingLabel && (
                <div className="cxr-card-field">
                  <dt>封装格式</dt>
                  <dd>{pubKey.encodingLabel}</dd>
                </div>
              )}
              <div className="cxr-card-field">
                <dt>X 坐标 (256-bit / 32 B)</dt>
                <dd className="cxr-code-block">{pubKey.xHex}</dd>
              </div>
              <div className="cxr-card-field">
                <dt>Y 坐标 (256-bit / 32 B)</dt>
                <dd className="cxr-code-block">{pubKey.yHex}</dd>
              </div>
            </dl>
          </article>
        )}

        {sig && (
          <article className="cxr-card">
            <div className="cxr-card-head">
              <h4 className="cxr-card-title">SM2 签名分量 (r, s)</h4>
              <button
                type="button"
                className="cxr-action-btn"
                onClick={() => flashCopy(`${sig.rHex}${sig.sHex}`, "✓ 已复制 64B r‖s")}
              >
                复制 r‖s
              </button>
            </div>
            <dl className="cxr-card-dl">
              <div className="cxr-card-field">
                <dt>编码与标量范围校验 (1 ≤ r, s &lt; n)</dt>
                <dd style={{ color: sig.rsValid ? "#047857" : "#be123c", fontWeight: 600 }}>
                  {sig.encoding} · {sig.rsValid ? "✓ 合法" : "✕ 越界"}
                </dd>
              </div>
              <div className="cxr-card-field">
                <dt>分量 r（256-bit · ASN.1 占 {sig.rRawBytes} B）</dt>
                <dd className="cxr-code-block">{sig.rHex}</dd>
              </div>
              <div className="cxr-card-field">
                <dt>分量 s（256-bit · ASN.1 占 {sig.sRawBytes} B）</dt>
                <dd className="cxr-code-block">{sig.sHex}</dd>
              </div>
            </dl>
          </article>
        )}

        {(analysis.mainBodySm3Hex || pkcs7) && (
          <article className="cxr-card">
            <div className="cxr-card-head">
              <h4 className="cxr-card-title">&lt;MainBody&gt; 原文与国密 SM3 摘要核验</h4>
              {analysis.mainBodySm3Hex && (
                <button
                  type="button"
                  className="cxr-action-btn"
                  onClick={() => flashCopy(analysis.mainBodySm3Hex, "✓ 已复制 SM3 摘要")}
                >
                  复制 SM3
                </button>
              )}
            </div>
            <dl className="cxr-card-dl">
              {pkcs7 && (
                <div className="cxr-card-field">
                  <dt>PKCS#7 封装标准与模式</dt>
                  <dd>
                    {pkcs7.standard} ·{" "}
                    {pkcs7.attached
                      ? `Attached 内嵌原文 (${pkcs7.embeddedBytesLength} B)`
                      : "Detached 分离签名"}
                    {pkcs7.signer?.hasSignedAttrs ? " · 含 SignedAttrs" : " · 直接签名原文"}
                  </dd>
                </div>
              )}
              {pkcs7?.contentMatch && (
                <div className="cxr-card-field">
                  <dt>内嵌原文 vs 报文 &lt;MainBody&gt; 逐字节比对</dt>
                  <dd
                    style={{
                      color: pkcs7.contentMatch.ok ? "#047857" : "#be123c",
                      fontWeight: 600,
                    }}
                  >
                    {pkcs7.contentMatch.ok
                      ? `✓ 完全一致（${pkcs7.contentMatch.embeddedLen} B UTF-8）`
                      : `✕ 不一致（内嵌 ${pkcs7.contentMatch.embeddedLen} B ≠ 报文 ${pkcs7.contentMatch.mainBodyLen} B）`}
                  </dd>
                </div>
              )}
              {pkcs7?.digestCheck && (
                <div className="cxr-card-field">
                  <dt>SignedAttrs messageDigest ({pkcs7.digestCheck.algoName}) 验算</dt>
                  <dd
                    style={{
                      color: pkcs7.digestCheck.ok ? "#047857" : "#be123c",
                      fontWeight: 600,
                    }}
                  >
                    {pkcs7.digestCheck.ok
                      ? "✓ 逐位匹配 · 报文体未被篡改"
                      : "✕ 摘要不匹配 · 报文体可能存在换行/编码差异或已被篡改"}
                  </dd>
                </div>
              )}
              {analysis.mainBodySm3Hex && (
                <div className="cxr-card-field">
                  <dt>
                    &lt;MainBody&gt; 纯前端 SM3 杂凑值
                    {analysis.mainBodyLength != null ? `（${analysis.mainBodyLength} B UTF-8）` : ""}
                  </dt>
                  <dd className="cxr-code-block">{analysis.mainBodySm3Hex}</dd>
                </div>
              )}
            </dl>
          </article>
        )}
      </div>
    );
  };

  return (
    <div className="cxr-root">
      <div className="cxr-toolbar">
        <div className="cxr-toolbar-left">
          <span className="cxr-kind-chip">{analysis.kindLabel}</span>
          {tagName && <span className="cxr-meta-chip">&lt;{tagName}&gt;</span>}
          <span className="cxr-meta-chip">
            {analysis.inputEncoding} · {analysis.bytes.length.toLocaleString()} B
            {analysis.flatNodes?.length ? ` · ${analysis.flatNodes.length} 节点` : ""}
          </span>
        </div>
        <div className="cxr-toolbar-right">
          {analysis.ok && (
            <div className="cxr-tabs" role="tablist" aria-label="X 光视图切换">
              <button
                type="button"
                role="tab"
                aria-selected={view === "split"}
                className={`cxr-tab${view === "split" ? " is-active" : ""}`}
                onClick={() => setView("split")}
              >
                ASN.1 + Hex 双向透视
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={view === "cards"}
                className={`cxr-tab${view === "cards" ? " is-active" : ""}`}
                onClick={() => setView("cards")}
              >
                密码学要素卡片
              </button>
            </div>
          )}
          <button
            type="button"
            className="cxr-action-btn"
            onClick={() => flashCopy(rawValue, "✓ 已复制原始编码")}
          >
            复制原值
          </button>
          {fullHex && (
            <button
              type="button"
              className="cxr-action-btn"
              onClick={() => flashCopy(fullHex, "✓ 已复制完整 HEX")}
            >
              复制 HEX
            </button>
          )}
        </div>
      </div>

      {analysis.healthPills?.length > 0 && (
        <div className="cxr-health-bar">
          {analysis.healthPills.map((pill) => (
            <button
              key={pill.key}
              type="button"
              className={`cxr-health-pill ${pill.ok ? "is-ok" : "is-err"}`}
              title={pill.nodeId ? "点击定位并锁定对应 ASN.1 节点" : pill.text}
              onClick={() => {
                if (pill.nodeId) {
                  setView("split");
                  pinNode(pill.nodeId, null, true);
                }
              }}
            >
              {pill.text}
            </button>
          ))}
        </div>
      )}

      {!analysis.ok ? (
        <div className="cxr-error-box">
          <strong>解剖解析受限：</strong>
          {analysis.error}
        </div>
      ) : view === "cards" ? (
        renderSummaryCards()
      ) : (
        <>
          {renderHud()}
          <div className="cxr-split">
            {/* 左栏：ASN.1 TLV 语义结构树 */}
            <section className="cxr-pane">
              <div className="cxr-pane-head">
                <span className="cxr-pane-title">ASN.1 TLV 语义结构树</span>
                <div className="cxr-pane-tools">
                  <button
                    type="button"
                    className="cxr-mini-btn"
                    onClick={() => setCollapsedIds(new Set())}
                  >
                    展开全部
                  </button>
                  <button
                    type="button"
                    className="cxr-mini-btn"
                    onClick={collapseDeepNodes}
                  >
                    收起深层
                  </button>
                </div>
              </div>
              <div
                className="cxr-tree-body"
                onMouseLeave={() => {
                  setHoverNodeId(null);
                  setHoverByteIdx(null);
                }}
              >
                {visibleTreeRows.map((node) => {
                  const hasChildren = Boolean(node.children?.length);
                  const isCollapsed = collapsedIds.has(node.id);
                  const isPinned = pinnedNodeId === node.id;
                  const isActive = activeNodeId === node.id;
                  const safeDepth = Math.min(node.depth, 7);

                  return (
                    <div
                      key={node.id}
                      className={`cxr-tree-row${isActive ? " is-active" : ""}${
                        isPinned ? " is-pinned" : ""
                      }${node.fault ? " is-fault" : ""}`}
                      style={{
                        ...nodeCssVars(node.fault ? "fault" : node.group),
                        "--depth": safeDepth,
                      }}
                      onMouseEnter={() => {
                        setHoverNodeId(node.id);
                        setHoverByteIdx(null);
                      }}
                      onClick={() => pinNode(node.id, null, true)}
                    >
                      {hasChildren ? (
                        <button
                          type="button"
                          className="cxr-tree-caret"
                          aria-label={isCollapsed ? "展开子节点" : "折叠子节点"}
                          onClick={(e) => toggleCollapse(node.id, e)}
                        >
                          {isCollapsed ? "▸" : "▾"}
                        </button>
                      ) : (
                        <span className="cxr-tree-caret-spacer" aria-hidden="true" />
                      )}
                      <span className="cxr-tree-dot" aria-hidden="true" />
                      <div className="cxr-tree-main">
                        <span className="cxr-tree-label" title={node.semanticLabel}>
                          {node.semanticLabel}
                        </span>
                        {node.decodedText && (
                          <span className="cxr-tree-preview" title={node.decodedText}>
                            {node.decodedText}
                          </span>
                        )}
                      </div>
                      <span className="cxr-tree-tag-badge">{node.tagLabel}</span>
                      <span className="cxr-tree-size">{node.totalLength}B</span>
                    </div>
                  );
                })}
              </div>
            </section>

            {/* 右栏：16 字节 TLV 十六进制字节矩阵 */}
            <section className="cxr-pane">
              <div className="cxr-pane-head">
                <span className="cxr-pane-title">十六进制 TLV 字节矩阵</span>
                <div className="cxr-tlv-legend">
                  <span className="cxr-tlv-legend-item">
                    <span className="cxr-tlv-swatch is-t" />
                    T 标签
                  </span>
                  <span className="cxr-tlv-legend-item">
                    <span className="cxr-tlv-swatch is-l" />
                    L 长度
                  </span>
                  <span className="cxr-tlv-legend-item">
                    <span className="cxr-tlv-swatch is-v" />
                    V 值域
                  </span>
                </div>
              </div>
              <div
                ref={hexBodyRef}
                className={`cxr-hex-body${activeNode ? " has-active" : ""}`}
                style={{
                  "--active-val-bg": activePalette.soft,
                  "--active-val-border": activePalette.border,
                }}
                onMouseLeave={() => {
                  setHoverNodeId(null);
                  setHoverByteIdx(null);
                }}
              >
                {hexRows.map((row) => (
                  <div
                    key={row.rowIndex}
                    data-hex-row={row.rowIndex}
                    className="cxr-hex-row"
                  >
                    <span className="cxr-hex-offset">{row.offsetHex}</span>
                    <div className="cxr-hex-cells">
                      {row.cells.map((cell, colIdx) => {
                        if (cell.empty) {
                          return (
                            <span
                              key={colIdx}
                              className={`cxr-hex-cell is-empty${
                                colIdx === 7 ? " is-mid-gap" : ""
                              }`}
                            >
                              --
                            </span>
                          );
                        }
                        let tlvCls = "";
                        if (activeNode) {
                          if (
                            cell.idx >= activeNode.tagStart &&
                            cell.idx < activeNode.tagEnd
                          ) {
                            tlvCls = " is-tlv-tag";
                          } else if (
                            cell.idx >= activeNode.lenStart &&
                            cell.idx < activeNode.lenEnd
                          ) {
                            tlvCls = " is-tlv-len";
                          } else if (
                            cell.idx >= activeNode.valStart &&
                            cell.idx < activeNode.valEnd
                          ) {
                            tlvCls = " is-tlv-val";
                          }
                        }
                        const isHoverByte = activeByteIdx === cell.idx;
                        return (
                          <span
                            key={colIdx}
                            className={`cxr-hex-cell${
                              colIdx === 7 ? " is-mid-gap" : ""
                            }${tlvCls}${isHoverByte ? " is-hover-byte" : ""}`}
                            onMouseEnter={() => {
                              const hit = findDeepestNodeForByte(
                                analysis.flatNodes,
                                cell.idx,
                              );
                              setHoverNodeId(hit?.id ?? null);
                              setHoverByteIdx(cell.idx);
                            }}
                            onClick={() => {
                              const hit = findDeepestNodeForByte(
                                analysis.flatNodes,
                                cell.idx,
                              );
                              if (hit) {
                                pinNode(hit.id, cell.idx, false);
                              }
                            }}
                          >
                            {cell.hex}
                          </span>
                        );
                      })}
                    </div>
                    <span className="cxr-hex-ascii">{row.ascii}</span>
                  </div>
                ))}

                {!showAllHex && analysis.bytes.length > HEX_PREVIEW_LIMIT && (
                  <div className="cxr-hex-trunc-bar">
                    <span>
                      当前展示前 {HEX_PREVIEW_LIMIT.toLocaleString()} /{" "}
                      {analysis.bytes.length.toLocaleString()} 字节（保持流畅渲染）
                    </span>
                    <button
                      type="button"
                      className="cxr-mini-btn"
                      onClick={() => setShowAllHex(true)}
                    >
                      展开全部字节
                    </button>
                  </div>
                )}
              </div>
            </section>
          </div>
        </>
      )}
    </div>
  );
}

/**
 * 全宽居中「国密 SM2 / PKCS#7 签章与证书 X 光解剖台」Portal 弹窗。
 */
export function CryptoSignatureXRayModal({
  open,
  onClose,
  title = "国密 SM2 / PKCS#7 签章 X 光解剖台",
  subtitle = "",
  rawValue = "",
  tagName = "",
  rawXml = null,
  mainBodyXml = null,
  businessDate = null,
  certificateMeta = null,
}) {
  const [hasPinned, setHasPinned] = useState(false);

  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape" && !hasPinned) {
        onClose?.();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, hasPinned, onClose]);

  if (!open || typeof document === "undefined") return null;

  return createPortal(
    <div
      className="cxr-modal-backdrop"
      role="dialog"
      aria-modal="true"
      aria-label={title}
      onClick={(event) => {
        if (event.target === event.currentTarget) {
          onClose?.();
        }
      }}
    >
      <div className="cxr-modal-shell">
        <header className="cxr-modal-head">
          <div className="cxr-modal-title-group">
            <div className="cxr-modal-title-row">
              <h3>{title}</h3>
              {tagName && <span className="cxr-modal-badge">&lt;{tagName}&gt;</span>}
            </div>
            <p className="cxr-modal-sub">
              {subtitle ||
                "纯前端零后端解码 ASN.1 DER TLV 字节切面、SM2 椭圆曲线方程与 GM/T 0004 SM3 杂凑验算"}
            </p>
          </div>
          <button
            type="button"
            className="cxr-modal-close"
            aria-label="关闭 X 光解剖台"
            onClick={onClose}
          >
            ✕
          </button>
        </header>
        <div className="cxr-modal-body">
          <CryptoSignatureXRay
            rawValue={rawValue}
            tagName={tagName}
            rawXml={rawXml}
            mainBodyXml={mainBodyXml}
            businessDate={businessDate}
            certificateMeta={certificateMeta}
            resetKey={`${tagName}-${rawValue?.slice?.(0, 24) ?? ""}`}
            onPinnedChange={setHasPinned}
          />
        </div>
      </div>
    </div>,
    document.body,
  );
}

/**
 * 嵌入报文详情的紧凑「国密签章 / 公钥 X 光速览条」：
 * 自动探测 XML 中的 PtcptSgntr / CdesSgntr / CPEPk / MbrPk / PukCpeEnc / Cert，
 * 零视觉冗余地展示实时密码学验算胶囊，并一键唤起全屏 ASN.1 TLV X 光解剖台。
 */
export function CryptoSignatureStrip({ rawXml, messageCode = "" }) {
  const { businessDate } = useBusinessDate();
  const tags = useMemo(() => extractInspectableCryptoTags(rawXml), [rawXml]);
  const [selectedIdx, setSelectedIdx] = useState(0);
  const [modalOpen, setModalOpen] = useState(false);

  useEffect(() => {
    setSelectedIdx(0);
    setModalOpen(false);
  }, [rawXml]);

  const currentTag = tags[selectedIdx] || tags[0] || null;

  const quickAnalysis = useMemo(() => {
    if (!currentTag) return null;
    return analyzeCryptoArtifact(currentTag.value, {
      tagName: currentTag.tagName,
      rawXml,
      businessDate,
    });
  }, [currentTag, rawXml, businessDate]);

  if (!currentTag || !quickAnalysis) return null;

  return (
    <>
      <div className="cxr-strip">
        <div className="cxr-strip-top">
          <div className="cxr-strip-left">
            <span className="cxr-strip-title">国密签章 / 公钥 X 光透视</span>
            <div className="cxr-strip-tag-tabs">
              {tags.map((item, idx) => (
                <button
                  key={item.key}
                  type="button"
                  className={`cxr-strip-tag-btn${idx === selectedIdx ? " is-active" : ""}`}
                  onClick={() => setSelectedIdx(idx)}
                >
                  &lt;{item.tagName}&gt;
                </button>
              ))}
            </div>
          </div>
          <button
            type="button"
            className="cxr-strip-open-btn"
            onClick={() => setModalOpen(true)}
          >
            打开 ASN.1 X 光解剖台 →
          </button>
        </div>
        {quickAnalysis.healthPills?.length > 0 && (
          <div className="cxr-strip-pills">
            {quickAnalysis.healthPills.map((pill) => (
              <span
                key={pill.key}
                className={`cxr-strip-pill ${pill.ok ? "is-ok" : "is-err"}`}
                title={pill.text}
              >
                {pill.text}
              </span>
            ))}
          </div>
        )}
      </div>

      <CryptoSignatureXRayModal
        open={modalOpen}
        onClose={() => setModalOpen(false)}
        title={`国密 SM2 / PKCS#7 X 光解剖台${messageCode ? ` · ${messageCode}` : ""}`}
        subtitle={`正在解剖 <${currentTag.tagName}>（${quickAnalysis.kindLabel} · ${quickAnalysis.bytes.length} B）`}
        rawValue={currentTag.value}
        tagName={currentTag.tagName}
        rawXml={rawXml}
        businessDate={businessDate}
      />
    </>
  );
}

export { CRYPTO_INSPECTABLE_TAGS };
