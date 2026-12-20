/**
 * 票据包号跨列表跳转的返回上下文。
 *
 * <p>报文查询、异常处理、异步下行和撤销业务点击票据包号跳到票据查询后，需要保留
 * “从哪里来、原来滚到哪里、原来点的是哪一行”。筛选条件、页码和选中记录已经保存在
 * `App` 状态中，切页不会丢失；本模块负责在跳转瞬间记录页面级和列表级滚动位置以及
 * 来源行主键，并在返回来源页后还原。来源页列表容器通过稳定的 `data-scroll-key`
 * （等于页面 id）标记，来源行通过 `data-row-key` 标记，避免依赖表格在 DOM 中的顺序。
 */

/**
 * 在来源页查找带 `data-scroll-key` 的列表滚动容器。
 *
 * @param {string} pageId 来源页面 id，例如 `messages`、`downlinks`。
 * @returns {HTMLElement|null} 匹配的滚动容器；来源页没有独立滚动容器时返回 `null`。
 */
function findListScroller(pageId) {
  const candidates = document.querySelectorAll("[data-scroll-key]");
  for (const candidate of candidates) {
    if (candidate.dataset.scrollKey === pageId) {
      return candidate;
    }
  }
  if (pageId === "subjects") {
    for (const candidate of candidates) {
      if (String(candidate.dataset.scrollKey ?? "").startsWith("subject-")) {
        return candidate;
      }
    }
  }
  return null;
}

/**
 * 在来源列表容器内按主键查找来源行。
 *
 * @param {HTMLElement|null} scroller 来源列表滚动容器。
 * @param {string|null} rowKey 来源页行的稳定主键。
 * @returns {HTMLElement|null} 匹配的表格行或卡片。
 */
function findListRow(scroller, rowKey) {
  if (!rowKey) return null;
  const scope = scroller ?? document;
  const rows = scope.querySelectorAll("[data-row-key]");
  for (const row of rows) {
    if (row.dataset.rowKey === rowKey) {
      return row;
    }
  }
  return null;
}

/**
 * 记录跳转前的来源页、来源行和滚动位置。
 *
 * <p>窗口滚动位置保存整页浏览位置；列表滚动位置保存表格自身的横向、纵向偏移。
 * 来源页 hash 一并保存，返回时恢复筛选参数对应的地址。`rowKey` 为空时只恢复滚动，
 * 不改变行级定位。
 *
 * @param {{pageId: string, pageLabel: string, hash: string, rowKey?: string|null}} origin
 *        来源页面信息，包含票据包号所在行的稳定主键。
 * @returns {object} 可序列化并放入 React 状态的返回上下文。
 */
export function captureBillReturnContext({ pageId, pageLabel, hash, rowKey }) {
  const scroller = findListScroller(pageId);
  const fallbackHash = hash && hash !== "#" ? hash : `#${pageId}`;
  return {
    pageId,
    pageLabel: pageLabel || pageId,
    hash: fallbackHash.startsWith("#") ? fallbackHash : `#${fallbackHash}`,
    rowKey: rowKey === null || rowKey === undefined ? null : String(rowKey),
    windowScrollX: Number(window.scrollX) || 0,
    windowScrollY: Number(window.scrollY) || 0,
    listScrollTop: scroller ? scroller.scrollTop : 0,
    listScrollLeft: scroller ? scroller.scrollLeft : 0,
  };
}

/**
 * 还原来源页的窗口和列表滚动位置，并保证来源行在列表可视区内。
 *
 * <p>返回来源页时列表数据仍保存在 `App` 状态中，行会在首次渲染时立即出现；来源页
 * 自己的刷新请求完成后可能重新渲染，因此调用方可以间隔重试几次，确保滚动位置在
 * 数据刷新后仍然停留原处。若来源行因刷新或重排跑出列表可视区，只调整列表容器自身
 * 的滚动位置，不移动整个窗口，避免破坏返回条和页面顶部结构。
 *
 * @param {object} context `captureBillReturnContext` 返回的上下文。
 * @returns {void}
 */
export function restoreBillReturnContext(context) {
  if (!context) return;
  window.scrollTo(context.windowScrollX, context.windowScrollY);
  const scroller = findListScroller(context.pageId);
  if (!scroller) return;
  scroller.scrollTop = context.listScrollTop;
  scroller.scrollLeft = context.listScrollLeft;
  const row = findListRow(scroller, context.rowKey);
  if (!row) return;
  const scrollerRect = scroller.getBoundingClientRect();
  const rowRect = row.getBoundingClientRect();
  if (rowRect.top >= scrollerRect.top && rowRect.bottom <= scrollerRect.bottom) {
    return;
  }
  scroller.scrollTop +=
    rowRect.top -
    scrollerRect.top -
    Math.max(0, (scroller.clientHeight - rowRect.height) / 2);
}
