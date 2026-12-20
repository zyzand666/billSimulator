import { parseSubrangeNumbers } from "../utils/subrange";
import { IdMicroscope } from "./IdMicroscope";

/**
 * 票据包号跳转入口。
 *
 * <p>报文查询、异常处理、异步下行和撤销业务列表的票据包号列共用该组件：保持票据包号的
 * 深蓝高亮样式，点击后按包号和当前行子票区间跳到票据查询，由票据查询页定位、选中目标
 * 票据并打开交易链路详情。渲染为按钮以便键盘聚焦，同时阻止触发整行的选中事件。跳转时
 * 一并带出来源行的 `data-row-key`，供票据查询页返回来源页后高亮原记录。
 */
export function BillPackageLink({ packageNo, subrange, onOpenBill, rowKey = null }) {
  const value = String(packageNo ?? "").trim();
  if (!value) {
    return <>-</>;
  }
  const range = parseSubrangeNumbers(subrange);
  const rangeLabel = range ? `${range.start},${range.end}` : "";
  return (
    <IdMicroscope kind="packageNo" value={value} subrange={subrange}>
      <button
        type="button"
        className="bill-package-link"
        title={`在票据查询中查看票据包号 ${value}${
          rangeLabel ? `（子票区间 ${rangeLabel}）` : ""
        }`}
        onClick={(event) => {
          event.stopPropagation();
          const sourceRowKey =
            (rowKey !== null && rowKey !== undefined ? String(rowKey) : null) ??
            event.currentTarget.closest("tr")?.dataset.rowKey ??
            null;
          onOpenBill?.({
            packageNo: value,
            subrangeStart: range?.start ?? null,
            subrangeEnd: range?.end ?? null,
            sourceRowKey,
          });
        }}
      >
        {value}
      </button>
    </IdMicroscope>
  );
}
