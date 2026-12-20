/**
 * 票据对话链拆票步骤推导。
 *
 * <p>拆票说明完全由票据记录和报文子票区间计算，不依赖任何写死的区间：
 * 1. 选中票据本身是拆出的子票时，用 `splitBusinessCaseId` 找到创建它的业务申请报文；
 *    拆票前区间用业务申请报文当时的子票区间和父票据截止序号推算，不能直接用当前票据
 *    区间（本票后续可能再次被拆分），并在区间已变化时补充当前剩余区间。
 * 2. 选中票据是拆票后继续持有的剩余包时，链路里不覆盖自身区间的业务申请报文
 *    （由后端补充）就是拆出子票的步骤；拆包只取低序号部分，剩余包截止序号不变，
 *    因此来源区间为“子票起始序号 → 本票据截止序号”，剩余区间紧随其后。
 */

import { formatRangePair, parseSubrangeNumbers } from "./subrange.js";

/**
 * 计算选中子票的拆票来源区间。
 *
 * <p>实现要点：父票据带出的截止序号与本子票起始序号组成拆票前持有区间；
 * 只有来源区间严格宽于本子票时才返回，整包或无父票据时返回 `null`。
 *
 * @param {object|null} bill 选中的票据记录。
 * @returns {{start: number, end: number}|null} 拆票来源区间。
 */
export function resolveSplitSourceRange(bill) {
  if (!bill || bill.parentBillId == null) return null;
  if (
    bill.rangeStartNo == null ||
    bill.rangeEndNo == null ||
    bill.parentRangeEndNo == null
  ) {
    return null;
  }
  const range = {
    start: Number(bill.rangeStartNo),
    end: Number(bill.parentRangeEndNo),
  };
  return range.end > Number(bill.rangeEndNo) ? range : null;
}

/**
 * 生成票据对话链中每个拆票步骤的说明文本。
 *
 * @param {object|null} bill 选中的票据记录。
 * @param {Array<object>} conversation 覆盖该票据区间以及拆出其子票的报文列表。
 * @param {{start: number, end: number}|null} splitSourceRange 父票据带出的拆票来源区间。
 * @returns {Map<number, {note: string}>} 以报文主键为键的拆票说明。
 */
export function buildSplitSteps(bill, conversation, splitSourceRange) {
  const steps = new Map();
  if (!bill || bill.rangeStartNo == null || bill.rangeEndNo == null) {
    return steps;
  }
  const messages = Array.isArray(conversation) ? conversation : [];
  const billRange = {
    start: Number(bill.rangeStartNo),
    end: Number(bill.rangeEndNo),
  };

  if (bill.splitBusinessCaseId != null) {
    const candidates = messages
      .map((message, index) => ({ message, index }))
      .filter(
        ({ message }) => message.businessCaseId === bill.splitBusinessCaseId,
      );
    if (candidates.length > 0) {
      const exact =
        candidates.find(({ message }) => {
          const range = parseSubrangeNumbers(message.businessSubrange);
          return (
            range != null &&
            range.start === billRange.start &&
            range.end === billRange.end
          );
        }) ?? candidates[0];
      const originRange = parseSubrangeNumbers(exact.message.businessSubrange);
      const childRange = originRange ?? billRange;
      const parentEnd = splitSourceRange?.end;
      const source =
        parentEnd != null && parentEnd > childRange.end
          ? { start: childRange.start, end: parentEnd }
          : null;
      let note = source
        ? `拆票发生在此步骤：由 ${formatRangePair(source)} 拆出本子票 ${formatRangePair(childRange)}`
        : `拆票发生在此步骤：本子票 ${formatRangePair(billRange)} 由该业务拆出`;
      if (
        source &&
        (childRange.start !== billRange.start ||
          childRange.end !== billRange.end)
      ) {
        note += `；本票当前区间为 ${formatRangePair(billRange)}`;
      }
      steps.set(exact.message.id, {
        kind: "in",
        note,
      });
    }
  }

  messages.forEach((message) => {
    if (steps.has(message.id)) return;
    const range = parseSubrangeNumbers(message.businessSubrange);
    if (range == null) return;
    const coversBill =
      range.start <= billRange.start && range.end >= billRange.end;
    if (!coversBill) {
      const hasSource = range.end < billRange.end;
      const source = hasSource
        ? { start: range.start, end: billRange.end }
        : null;
      const remaining = hasSource
        ? { start: range.end + 1, end: billRange.end }
        : null;
      steps.set(message.id, {
        kind: "out",
        note: source
          ? `拆票发生在此步骤：由 ${formatRangePair(source)} 拆出子票 ${formatRangePair(range)}，剩余 ${formatRangePair(remaining)}`
          : `拆票发生在此步骤：从本票据拆出子票 ${formatRangePair(range)}`,
      });
    }
  });
  return steps;
}
