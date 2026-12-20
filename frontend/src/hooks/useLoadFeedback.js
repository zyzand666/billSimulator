import { useCallback } from "react";
import { subrangeQueryValue } from "../utils/subrange";

export function filtersEqual(left, right) {
  const keys = Object.keys(left);
  return keys.every((name) => left[name] === right[name]);
}

export function appendQueryFilter(params, name, value) {
  const normalized =
    name === "subrangeStart" || name === "subrangeEnd"
      ? subrangeQueryValue(value)
      : String(value ?? "").trim();
  if (normalized) params.set(name, normalized);
}

export function loadFailure(url, status) {
  const error = new Error(status ? `HTTP ${status}` : "网络异常");
  error.loadUrl = url;
  error.loadStatus = status ?? null;
  return error;
}

export function endpointLabel(url) {
  try {
    return new URL(url, window.location.href).pathname;
  } catch {
    return String(url);
  }
}

/**
 * 把加载函数包装成“失败可上报、轮询不中断、AbortError 静默忽略”的版本。
 */
export function useLoadFeedback(loader, url, onError, onSuccess, pageScope = null) {
  return useCallback(
    async (signal) => {
      try {
        const result = await loader(signal);
        onSuccess(url, pageScope);
        return result;
      } catch (error) {
        if (error?.name === "AbortError") {
          return undefined;
        }
        onError(url, error, pageScope);
        return undefined;
      }
    },
    [loader, url, onError, onSuccess, pageScope],
  );
}
