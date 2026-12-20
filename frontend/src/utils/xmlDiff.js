import { formatXmlForDisplay } from "./formatters";

const MAX_LCS_CELLS = 400_000;

/**
 * 格式化并按行切分 XML 文本。
 *
 * @param {string|null|undefined} rawXml 原始 XML 字符串。
 * @returns {string[]} 格式化后的逐行数组。
 */
function splitXmlLines(rawXml) {
  const formatted = formatXmlForDisplay(rawXml);
  if (!formatted) return [];
  return formatted.replace(/\r\n?/g, "\n").split("\n");
}

/**
 * 计算两段格式化 XML 的逐行 Diff。
 *
 * <p>先剥离首尾完全一致的前缀与后缀行，再在核心差异区间运行 LCS 动态规划；
 * 若超大报文的核心区间行数乘积超过阈值，自动降级为同步逐行比对，避免阻塞主线程。
 *
 * @param {string|null|undefined} leftXml 左侧（基准）报文原始 XML。
 * @param {string|null|undefined} rightXml 右侧（对比）报文原始 XML。
 * @returns {{
 *   rows: Array<{type: "equal"|"added"|"removed", leftLine: number|null, rightLine: number|null, text: string}>,
 *   stats: {added: number, removed: number, unchanged: number},
 *   degraded: boolean
 * }}
 */
export function computeXmlLineDiff(leftXml, rightXml) {
  const leftLines = splitXmlLines(leftXml);
  const rightLines = splitXmlLines(rightXml);

  let prefix = 0;
  while (
    prefix < leftLines.length &&
    prefix < rightLines.length &&
    leftLines[prefix] === rightLines[prefix]
  ) {
    prefix += 1;
  }

  let leftEnd = leftLines.length - 1;
  let rightEnd = rightLines.length - 1;
  while (
    leftEnd >= prefix &&
    rightEnd >= prefix &&
    leftLines[leftEnd] === rightLines[rightEnd]
  ) {
    leftEnd -= 1;
    rightEnd -= 1;
  }

  const rows = [];
  for (let i = 0; i < prefix; i += 1) {
    rows.push({
      type: "equal",
      leftLine: i + 1,
      rightLine: i + 1,
      text: leftLines[i],
    });
  }

  const leftMid = leftLines.slice(prefix, leftEnd + 1);
  const rightMid = rightLines.slice(prefix, rightEnd + 1);
  let degraded = false;

  if (leftMid.length === 0) {
    for (let j = 0; j < rightMid.length; j += 1) {
      rows.push({
        type: "added",
        leftLine: null,
        rightLine: prefix + j + 1,
        text: rightMid[j],
      });
    }
  } else if (rightMid.length === 0) {
    for (let i = 0; i < leftMid.length; i += 1) {
      rows.push({
        type: "removed",
        leftLine: prefix + i + 1,
        rightLine: null,
        text: leftMid[i],
      });
    }
  } else if (leftMid.length * rightMid.length > MAX_LCS_CELLS) {
    degraded = true;
    const maxLen = Math.max(leftMid.length, rightMid.length);
    for (let i = 0; i < maxLen; i += 1) {
      const hasLeft = i < leftMid.length;
      const hasRight = i < rightMid.length;
      if (hasLeft && hasRight && leftMid[i] === rightMid[i]) {
        rows.push({
          type: "equal",
          leftLine: prefix + i + 1,
          rightLine: prefix + i + 1,
          text: leftMid[i],
        });
      } else {
        if (hasLeft) {
          rows.push({
            type: "removed",
            leftLine: prefix + i + 1,
            rightLine: null,
            text: leftMid[i],
          });
        }
        if (hasRight) {
          rows.push({
            type: "added",
            leftLine: null,
            rightLine: prefix + i + 1,
            text: rightMid[i],
          });
        }
      }
    }
  } else {
    const m = leftMid.length;
    const n = rightMid.length;
    const cols = n + 1;
    const dp = new Int32Array((m + 1) * cols);

    for (let i = m - 1; i >= 0; i -= 1) {
      const rowOffset = i * cols;
      const nextRowOffset = (i + 1) * cols;
      for (let j = n - 1; j >= 0; j -= 1) {
        if (leftMid[i] === rightMid[j]) {
          dp[rowOffset + j] = dp[nextRowOffset + j + 1] + 1;
        } else {
          const down = dp[nextRowOffset + j];
          const right = dp[rowOffset + j + 1];
          dp[rowOffset + j] = down >= right ? down : right;
        }
      }
    }

    let i = 0;
    let j = 0;
    while (i < m && j < n) {
      if (leftMid[i] === rightMid[j]) {
        rows.push({
          type: "equal",
          leftLine: prefix + i + 1,
          rightLine: prefix + j + 1,
          text: leftMid[i],
        });
        i += 1;
        j += 1;
      } else if (dp[(i + 1) * cols + j] >= dp[i * cols + j + 1]) {
        rows.push({
          type: "removed",
          leftLine: prefix + i + 1,
          rightLine: null,
          text: leftMid[i],
        });
        i += 1;
      } else {
        rows.push({
          type: "added",
          leftLine: null,
          rightLine: prefix + j + 1,
          text: rightMid[j],
        });
        j += 1;
      }
    }
    while (i < m) {
      rows.push({
        type: "removed",
        leftLine: prefix + i + 1,
        rightLine: null,
        text: leftMid[i],
      });
      i += 1;
    }
    while (j < n) {
      rows.push({
        type: "added",
        leftLine: null,
        rightLine: prefix + j + 1,
        text: rightMid[j],
      });
      j += 1;
    }
  }

  for (
    let i = leftEnd + 1, j = rightEnd + 1;
    i < leftLines.length && j < rightLines.length;
    i += 1, j += 1
  ) {
    rows.push({
      type: "equal",
      leftLine: i + 1,
      rightLine: j + 1,
      text: leftLines[i],
    });
  }

  let added = 0;
  let removed = 0;
  let unchanged = 0;
  for (const row of rows) {
    if (row.type === "added") added += 1;
    else if (row.type === "removed") removed += 1;
    else unchanged += 1;
  }

  return {
    rows,
    stats: { added, removed, unchanged },
    degraded,
  };
}

/**
 * 仅保留差异行及其前后指定行数的上下文，将其余连续相同行折叠为摘要占位项。
 *
 * @param {Array<{type: string, leftLine: number|null, rightLine: number|null, text: string}>} rows 完整 Diff 行列表。
 * @param {number} [contextRadius=2] 差异前后保留的上下文行数。
 * @returns {Array<object>} 折叠后的展示项列表。
 */
export function filterDiffWithContext(rows, contextRadius = 2) {
  if (!Array.isArray(rows) || rows.length === 0) return [];
  const keep = new Uint8Array(rows.length);
  for (let i = 0; i < rows.length; i += 1) {
    if (rows[i].type !== "equal") {
      const start = Math.max(0, i - contextRadius);
      const end = Math.min(rows.length - 1, i + contextRadius);
      for (let k = start; k <= end; k += 1) {
        keep[k] = 1;
      }
    }
  }

  const output = [];
  let hiddenCount = 0;
  for (let i = 0; i < rows.length; i += 1) {
    if (keep[i]) {
      if (hiddenCount > 0) {
        output.push({ type: "collapsed", count: hiddenCount, key: `c-${i}` });
        hiddenCount = 0;
      }
      output.push({ ...rows[i], key: `r-${i}` });
    } else {
      hiddenCount += 1;
    }
  }
  if (hiddenCount > 0) {
    output.push({
      type: "collapsed",
      count: hiddenCount,
      key: `c-end-${rows.length}`,
    });
  }
  return output;
}
