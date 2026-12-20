/**
 * 异步下行错误码的中文展示。
 *
 * <p>下行任务保存的是后端稳定错误码（如 `DOWNLINK_ENDPOINT_NOT_CONFIGURED`、
 * `HTTP_503`），列表和详情只展示中文含义，原始错误码通过 `title` 保留给排障使用。
 */

const DOWNLINK_ERROR_LABELS = {
  DOWNLINK_ENDPOINT_NOT_CONFIGURED: "未配置下行地址",
  MESSAGE_PAYLOAD_MISSING: "缺少报文字节",
  DELIVERY_FAILED: "投递失败",
  DOWNLINK_ENQUEUE_FAILED: "下行入队失败",
  DOWNLINK_PLAN_CANCELED: "计划已取消",
  DOWNLINK_NOT_FOUND: "任务不存在",
  DOWNLINK_NOT_FAILED: "任务不是发送失败状态",
};

/**
 * 把下行错误码转换为中文说明。
 *
 * @param {string|null|undefined} code 后端错误码，例如 `HTTP_503`。
 * @returns {string} 中文说明；没有错误码时返回 `-`，未知错误码返回“发送失败”。
 */
export function downlinkErrorLabel(code) {
  const text = String(code ?? "").trim();
  if (!text) return "-";
  const mapped = DOWNLINK_ERROR_LABELS[text];
  if (mapped) return mapped;
  const http = /^HTTP_(\d+)$/.exec(text);
  if (http) return `下游返回 HTTP ${http[1]}`;
  return "发送失败";
}
