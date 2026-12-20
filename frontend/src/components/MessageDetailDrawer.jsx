import { MESSAGE_LABELS } from "../constants/labels";
import { messageTypeCode } from "../utils/formatters";
import { MessageDetailBody } from "./MessageDetail";
import { SideDrawer } from "./SideDrawer";

/**
 * 报文详情抽屉：从票据对话链打开，与票据页并排叠放，不遮挡下层对话链。
 *
 * <p>抽屉只渲染报文详情正文，不渲染“对话链”时序；用户可以在左侧继续
 * 点击其他报文切换内容。打开和关闭的层叠行为由 `SideDrawer` 统一处理。
 */
export function MessageDetailDrawer({
  open,
  detail,
  detailOriginalMessageCode,
  loading,
  actionLoading = false,
  error,
  sendAction,
  copyXml,
  downloadXml,
  onOpenBill,
  onClose,
  nested = false,
  nestedOverlay = false,
  sourceLabel = "来自票据对话链的报文",
  hint = "左侧对话链仍可继续点击，切换查看其他报文",
  headerExtra = null,
  children,
}) {
  const message = detail?.message;
  const subtitle = message
    ? `${messageTypeCode(message.messageCode)} · ${
        MESSAGE_LABELS[message.messageCode] ?? message.messageCode
      }${message.businessPackageNo ? ` · 票据包号 ${message.businessPackageNo}` : ""}`
    : null;

  return (
    <SideDrawer
      open={open}
      title="报文详情"
      subtitle={subtitle ?? sourceLabel}
      hint={hint}
      nested={nested}
      nestedOverlay={nestedOverlay}
      resetKey={message?.id ?? null}
      onClose={onClose}
    >
      {headerExtra}
      {loading && <p className="empty">正在加载报文详情</p>}
      {!loading && error && <p className="empty">{error}</p>}
      {!loading && !error && detail && (
        <MessageDetailBody
          detail={detail}
          detailOriginalMessageCode={detailOriginalMessageCode}
          loading={actionLoading}
          sendAction={sendAction}
          copyXml={copyXml}
          downloadXml={downloadXml}
          onOpenBill={onOpenBill}
        />
      )}
      {!loading && !error && !detail && <p className="empty">暂无报文详情</p>}
      {children}
    </SideDrawer>
  );
}
