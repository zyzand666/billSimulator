import {
  Fragment,
  memo,
  useDeferredValue,
  useEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { FILE_TYPE_META, formatFileBytes } from "../constants/fileSchemas";
import { unlockAchievement } from "../utils/achievements";
import { BillPackageLink } from "./BillPackageLink";
import "../styles/reconciliation.css";

const VIRTUAL_THRESHOLD = 150;
const TABLE_ROW_HEIGHT = 30;
const RAW_ROW_HEIGHT = 22;
const VIRTUAL_OVERSCAN = 18;
const VIEWPORT_ESTIMATE_PX = 520;

const CONTENT_TYPE_LABELS = {
  TEXT: "文本内容",
  EMPTY: "空文件",
  BINARY: "二进制内容",
  NONE: "暂无文件产物",
};

function renderHighlighted(text, keyword) {
  const value = String(text ?? "");
  if (!keyword) return value || "—";
  const lower = value.toLowerCase();
  const needle = keyword.toLowerCase();
  if (!lower.includes(needle)) return value || "—";
  const parts = [];
  let cursor = 0;
  let matchIndex = lower.indexOf(needle, cursor);
  let key = 0;
  while (matchIndex !== -1) {
    if (matchIndex > cursor) {
      parts.push(<Fragment key={key++}>{value.slice(cursor, matchIndex)}</Fragment>);
    }
    parts.push(
      <mark key={key++} className="file-preview-mark">
        {value.slice(matchIndex, matchIndex + keyword.length)}
      </mark>,
    );
    cursor = matchIndex + keyword.length;
    matchIndex = lower.indexOf(needle, cursor);
  }
  if (cursor < value.length) {
    parts.push(<Fragment key={key++}>{value.slice(cursor)}</Fragment>);
  }
  return parts;
}

/**
 * 文件任务详情抽屉中的只读内容预览。
 *
 * <p>按任务号加载 `/api/files/{id}/content`，区分文本、TAR 内文件、空文件和二进制内容；
 * 针对已知 CPES 附录文件提供“结构化字段表 / 原始正文”双模式切换、关键字行内搜索高亮、
 * 票据包号及报文标识联动点击，完整字节始终通过下载接口获取。
 */
export const FileContentPreview = memo(function FileContentPreview({
  jobId,
  fileType = "",
  downloadable = false,
  onOpenBill = null,
  onOpenMessageById = null,
}) {
  const [state, setState] = useState({ loading: true, data: null, error: "" });
  const [copied, setCopied] = useState("");
  const [viewMode, setViewMode] = useState("table");
  const [searchKeyword, setSearchKeyword] = useState("");
  const deferredSearchKeyword = useDeferredValue(searchKeyword);
  const [hideEmptyReserved, setHideEmptyReserved] = useState(true);
  const [scrollTop, setScrollTop] = useState(0);
  const copyTimer = useRef(null);

  useEffect(() => {
    const controller = new AbortController();
    setState({ loading: true, data: null, error: "" });
    setCopied("");
    setSearchKeyword("");
    fetch(`/api/files/${jobId}/content`, { signal: controller.signal })
      .then((response) => {
        if (response.status === 404) throw new Error("未找到该文件任务");
        if (!response.ok) {
          throw new Error(`文件内容加载失败（HTTP ${response.status}）`);
        }
        return response.json();
      })
      .then((data) => {
        if (!controller.signal.aborted) {
          setState({ loading: false, data, error: "" });
          if (data?.available) unlockAchievement("file-detective");
        }
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        setState({ loading: false, data: null, error: error.message });
      });
    return () => controller.abort();
  }, [jobId]);

  useEffect(
    () => () => {
      if (copyTimer.current) window.clearTimeout(copyTimer.current);
    },
    [],
  );

  const data = state.data;
  const effectiveFileType = fileType || data?.fileType || "";
  const schemaColumns = FILE_TYPE_META[effectiveFileType]?.columns ?? [];
  const isText = data?.contentType === "TEXT";

  const parsedLines = useMemo(() => {
    if (!isText || !data?.content) return [];
    const lines = data.content.split(/\r\n|\n|\r/);
    if (lines.length > 0 && lines[lines.length - 1] === "") {
      lines.pop();
    }
    return lines.map((raw, index) => ({
      lineNo: index + 1,
      raw,
      cells: raw.split("|"),
    }));
  }, [data?.content, isText]);

  const canRenderTable = useMemo(() => {
    if (!isText || parsedLines.length === 0 || schemaColumns.length === 0) {
      return false;
    }
    return parsedLines.some((line) => line.cells.length > 1);
  }, [isText, parsedLines, schemaColumns.length]);

  useEffect(() => {
    setViewMode(canRenderTable ? "table" : "raw");
  }, [canRenderTable, jobId]);

  const keyword = deferredSearchKeyword.trim();
  const filteredLines = useMemo(() => {
    if (!keyword) return parsedLines;
    const lower = keyword.toLowerCase();
    return parsedLines.filter((line) => line.raw.toLowerCase().includes(lower));
  }, [keyword, parsedLines]);

  useEffect(() => {
    setScrollTop(0);
  }, [jobId, viewMode, keyword]);

  const isVirtualized = filteredLines.length > VIRTUAL_THRESHOLD;
  const rowHeight = viewMode === "table" && canRenderTable ? TABLE_ROW_HEIGHT : RAW_ROW_HEIGHT;
  const { visibleSlice, topSpacerPx, bottomSpacerPx } = useMemo(() => {
    if (!isVirtualized) {
      return {
        visibleSlice: filteredLines,
        topSpacerPx: 0,
        bottomSpacerPx: 0,
      };
    }
    const visibleCount = Math.ceil(VIEWPORT_ESTIMATE_PX / rowHeight);
    const start = Math.max(0, Math.floor(scrollTop / rowHeight) - VIRTUAL_OVERSCAN);
    const end = Math.min(filteredLines.length, start + visibleCount + VIRTUAL_OVERSCAN * 2);
    return {
      visibleSlice: filteredLines.slice(start, end),
      topSpacerPx: start * rowHeight,
      bottomSpacerPx: Math.max(0, (filteredLines.length - end) * rowHeight),
    };
  }, [filteredLines, isVirtualized, rowHeight, scrollTop]);

  const visibleColumns = useMemo(() => {
    if (!canRenderTable) return [];
    const maxCellCount = parsedLines.reduce(
      (max, line) => Math.max(max, line.cells.length),
      schemaColumns.length,
    );
    const cols = [];
    for (let idx = 0; idx < maxCellCount; idx += 1) {
      const def = schemaColumns[idx] ?? {
        idx: idx + 1,
        key: `col_${idx + 1}`,
        label: `字段 #${idx + 1}`,
      };
      const isReserved = def.key.startsWith("reserved");
      if (hideEmptyReserved && isReserved) {
        const hasAnyValue = parsedLines.some(
          (line) => String(line.cells[idx] ?? "").trim() !== "",
        );
        if (!hasAnyValue) continue;
      }
      cols.push({ ...def, cellIndex: idx });
    }
    return cols;
  }, [canRenderTable, hideEmptyReserved, parsedLines, schemaColumns]);

  const hasReservedColumns = schemaColumns.some((col) =>
    col.key.startsWith("reserved"),
  );

  const triggerCopy = async (text, label) => {
    if (!text) return;
    let ok = false;
    if (navigator.clipboard?.writeText) {
      try {
        await navigator.clipboard.writeText(text);
        ok = true;
      } catch {
        ok = false;
      }
    }
    if (!ok) {
      try {
        const textarea = document.createElement("textarea");
        textarea.value = text;
        textarea.setAttribute("readonly", "");
        textarea.style.position = "fixed";
        textarea.style.top = "-9999px";
        document.body.appendChild(textarea);
        textarea.select();
        ok = document.execCommand("copy");
        document.body.removeChild(textarea);
      } catch {
        ok = false;
      }
    }
    setCopied(ok ? label : "复制失败，请手动选择文本复制");
    if (copyTimer.current) window.clearTimeout(copyTimer.current);
    copyTimer.current = window.setTimeout(() => setCopied(""), 2200);
  };

  const metaParts = [];
  if (isText) {
    if (data.container === "TAR" && data.innerFileName) {
      metaParts.push(`TAR 内文件 ${data.innerFileName}`);
    }
    metaParts.push(data.encoding);
    metaParts.push(`${data.lineCount} 行`);
    if (data.recordCount !== null && data.recordCount !== undefined) {
      metaParts.push(`${data.recordCount} 条记录`);
    }
    metaParts.push(formatFileBytes(data.byteSize));
  }

  return (
    <section className="file-content-preview" aria-label="文件内容">
      <div className="file-content-head">
        <h3>文件内容</h3>
        {data?.available && (
          <div className="file-content-actions">
            {canRenderTable && (
              <div className="file-preview-mode-switch" role="group" aria-label="预览视图模式">
                <button
                  type="button"
                  className={viewMode === "table" ? "active" : ""}
                  aria-pressed={viewMode === "table"}
                  onClick={() => setViewMode("table")}
                >
                  结构化字段表
                </button>
                <button
                  type="button"
                  className={viewMode === "raw" ? "active" : ""}
                  aria-pressed={viewMode === "raw"}
                  onClick={() => setViewMode("raw")}
                >
                  原始正文
                </button>
              </div>
            )}
            {isText && (
              <button
                type="button"
                className="ghost"
                onClick={() =>
                  triggerCopy(
                    keyword
                      ? filteredLines.map((line) => line.raw).join("\n")
                      : data.content,
                    keyword ? "filtered" : "all",
                  )
                }
              >
                {copied === "all"
                  ? "已复制"
                  : copied === "filtered"
                    ? "已复制命中行"
                    : keyword
                      ? "复制命中行"
                      : "复制内容"}
              </button>
            )}
            {downloadable && (
              <a className="ghost button-link" href={`/api/files/${jobId}/download`}>
                下载原始文件
              </a>
            )}
          </div>
        )}
      </div>

      {state.loading && <p className="muted">正在加载文件内容…</p>}
      {state.error && (
        <p className="form-error" role="alert">
          {state.error}
        </p>
      )}
      {data && !data.available && (
        <p className="empty">{data.message ?? "该任务暂无文件内容。"}</p>
      )}

      {data?.available && (
        <>
          <div className="file-content-meta-bar">
            {isText ? (
              <p className="file-content-meta">
                {CONTENT_TYPE_LABELS.TEXT}
                {metaParts.length > 0 ? ` · ${metaParts.join(" · ")}` : ""}
              </p>
            ) : (
              <p className="file-content-meta">
                {CONTENT_TYPE_LABELS[data.contentType] ?? data.contentType}
                {data.byteSize !== null && data.byteSize !== undefined
                  ? ` · ${formatFileBytes(data.byteSize)}`
                  : ""}
              </p>
            )}

            {isText && parsedLines.length > 0 && (
              <div className="file-preview-tools">
                {viewMode === "table" && hasReservedColumns && (
                  <label className="file-preview-check">
                    <input
                      type="checkbox"
                      checked={hideEmptyReserved}
                      onChange={(event) => setHideEmptyReserved(event.target.checked)}
                    />
                    隐藏空预留列
                  </label>
                )}
                <input
                  type="search"
                  className="file-preview-search"
                  value={searchKeyword}
                  onChange={(event) => setSearchKeyword(event.target.value)}
                  placeholder="行内搜票号 / 报文ID / 金额…"
                  aria-label="文件内容行内搜索"
                />
                {keyword && (
                  <span className="file-preview-hit-count">
                    命中 {filteredLines.length} / {parsedLines.length} 行
                  </span>
                )}
              </div>
            )}
          </div>

          {isText && data.fieldSeparatorReplaced && (
            <p className="file-content-notice">
              字段分隔符 ESC（0x1B）在预览中解析为列或显示为“|”，下载文件仍保留原始字节。
            </p>
          )}
          {isText && data.truncated && (
            <p className="file-content-notice">
              文件较大，仅展示前 {data.previewLimitLines} 行 /{" "}
              {formatFileBytes(data.previewLimitBytes)}；完整内容请下载原始文件。
            </p>
          )}

          {isText && viewMode === "table" && canRenderTable && (
            <div
              className="file-preview-table-wrap"
              onScroll={
                isVirtualized
                  ? (event) => setScrollTop(event.currentTarget.scrollTop)
                  : undefined
              }
            >
              {filteredLines.length === 0 ? (
                <p className="empty">未找到包含“{keyword}”的文件记录行。</p>
              ) : (
                <table className="file-preview-table">
                  <thead>
                    <tr>
                      <th className="file-preview-lineno">#</th>
                      {visibleColumns.map((col) => (
                        <th key={col.key} title={`第 ${col.idx} 字段 · ${col.key}`}>
                          <span className="file-preview-col-idx">[{col.idx}]</span>
                          {col.label}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody>
                    {topSpacerPx > 0 && (
                      <tr aria-hidden="true">
                        <td
                          colSpan={visibleColumns.length + 1}
                          style={{ height: topSpacerPx, padding: 0, border: 0 }}
                        />
                      </tr>
                    )}
                    {visibleSlice.map((line) => (
                      <tr key={line.lineNo}>
                        <td className="file-preview-lineno mono">{line.lineNo}</td>
                        {visibleColumns.map((col) => {
                          const cellValue = line.cells[col.cellIndex] ?? "";
                          if (col.linkType === "bill" && onOpenBill && cellValue.trim()) {
                            const subrange =
                              col.subrangeIndex !== undefined
                                ? line.cells[col.subrangeIndex] ?? ""
                                : "";
                            return (
                              <td key={col.key} className="mono">
                                <BillPackageLink
                                  packageNo={cellValue}
                                  subrange={subrange}
                                  onOpenBill={onOpenBill}
                                  rowKey={`file:${jobId}`}
                                />
                              </td>
                            );
                          }
                          if (
                            col.linkType === "message" &&
                            onOpenMessageById &&
                            cellValue.trim()
                          ) {
                            return (
                              <td key={col.key} className="mono">
                                <button
                                  type="button"
                                  className="link-button file-preview-msg-link"
                                  title={`查看报文 ${cellValue} 详情`}
                                  onClick={() => onOpenMessageById(cellValue.trim())}
                                >
                                  {renderHighlighted(cellValue, keyword)}
                                </button>
                              </td>
                            );
                          }
                          return (
                            <td key={col.key} className="mono">
                              {renderHighlighted(cellValue, keyword)}
                            </td>
                          );
                        })}
                      </tr>
                    ))}
                    {bottomSpacerPx > 0 && (
                      <tr aria-hidden="true">
                        <td
                          colSpan={visibleColumns.length + 1}
                          style={{ height: bottomSpacerPx, padding: 0, border: 0 }}
                        />
                      </tr>
                    )}
                  </tbody>
                </table>
              )}
            </div>
          )}

          {isText && (viewMode === "raw" || !canRenderTable) && (
            <div
              className="file-content-body"
              tabIndex={0}
              aria-label="文件正文"
              onScroll={
                isVirtualized
                  ? (event) => setScrollTop(event.currentTarget.scrollTop)
                  : undefined
              }
            >
              {filteredLines.length === 0 ? (
                <span className="muted">
                  {keyword ? `未找到包含“${keyword}”的文本行` : "（空行）"}
                </span>
              ) : (
                <>
                  {topSpacerPx > 0 && (
                    <div aria-hidden="true" style={{ height: topSpacerPx }} />
                  )}
                  {visibleSlice.map((line) => (
                    <div className="file-raw-line" key={line.lineNo}>
                      <span className="file-raw-lineno">{line.lineNo}</span>
                      <span className="file-raw-text">
                        {renderHighlighted(line.raw, keyword)}
                      </span>
                    </div>
                  ))}
                  {bottomSpacerPx > 0 && (
                    <div aria-hidden="true" style={{ height: bottomSpacerPx }} />
                  )}
                </>
              )}
            </div>
          )}

          {data.contentType === "EMPTY" && (
            <p className="empty">空文件，无正文。</p>
          )}
          {data.contentType === "BINARY" && (
            <p className="empty">
              {data.message ?? "二进制内容无法直接预览，请下载原始文件。"}
            </p>
          )}
        </>
      )}
    </section>
  );
});
