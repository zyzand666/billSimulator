import { compactMessageId, messageTypeCode } from "../utils/formatters";
import { IdMicroscope } from "./IdMicroscope";

/**
 * 原消息 ID 跳转入口。
 *
 * <p>报文查询列表的“原消息 ID”列与报文详情面板共用该组件：外观与票据包号列保持一致
 * （深蓝文字、悬停和键盘聚焦时出现下划线），点击后阻止冒泡避免先触发当前行选中，
 * 并带出来源行主键和来源报文号，供报文查询页跨页定位、琥珀黄高亮及“返回上一条报文”使用。
 */
export function OriginalMessageLink({
  originalMessageId,
  originalMessageCode = null,
  compact = false,
  rowKey = null,
  sourceMessageCode = null,
  onOpenOriginalMessage,
}) {
  const value = String(originalMessageId ?? "").trim();
  if (!value) {
    return <>-</>;
  }
  const codeLabel = originalMessageCode
    ? messageTypeCode(originalMessageCode)
    : "";
  const title = `定位到原报文 ${value}${
    codeLabel && codeLabel !== "-" ? `（${codeLabel}）` : ""
  }`;
  return (
    <IdMicroscope kind="msgId" value={value}>
      <button
        type="button"
        className="bill-package-link original-message-link"
        title={title}
        onClick={(event) => {
          event.stopPropagation();
          const sourceRowKey =
            (rowKey !== null && rowKey !== undefined ? String(rowKey) : null) ??
            event.currentTarget.closest("tr")?.dataset.rowKey ??
            null;
          onOpenOriginalMessage?.({
            businessMessageId: value,
            sourceRowKey,
            sourceMessageCode,
          });
        }}
      >
        {compact ? compactMessageId(value) : value}
      </button>
    </IdMicroscope>
  );
}
