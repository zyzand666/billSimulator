/**
 * 轻量内部事件总线：集中收敛跨模块刷新与全局状态同步信号，
 * 替代散落全站的裸 window.dispatchEvent(new Event("...")) 字符串事件。
 */
export const APP_EVENTS = Object.freeze({
  SUBJECTS_REFRESH: "subjects-refresh",
  RESPONSE_POLICIES_REFRESH: "response-policies-refresh",
  SECURITY_REFRESH: "security-refresh",
  PUBLIC_CONTROL_REFRESH: "public-control-refresh",
  BUSINESS_INITIATION_REFRESH: "business-initiation-refresh",
  MESSAGE_TOTAL_SYNC: "message-total-sync",
  NOTIFY: "app-notify",
});

const listeners = new Map();

export function emitAppEvent(topic, detail) {
  const bucket = listeners.get(topic);
  if (bucket) {
    bucket.forEach((handler) => {
      try {
        handler(detail);
      } catch {
        // 单个订阅方异常不影响其他监听者
      }
    });
  }
  if (typeof window !== "undefined") {
    window.dispatchEvent(
      detail === undefined ? new Event(topic) : new CustomEvent(topic, { detail }),
    );
  }
}

export function onAppEvent(topic, handler) {
  if (typeof handler !== "function") return () => {};
  let bucket = listeners.get(topic);
  if (!bucket) {
    bucket = new Set();
    listeners.set(topic, bucket);
  }
  bucket.add(handler);
  return () => {
    const current = listeners.get(topic);
    if (!current) return;
    current.delete(handler);
    if (current.size === 0) {
      listeners.delete(topic);
    }
  };
}
