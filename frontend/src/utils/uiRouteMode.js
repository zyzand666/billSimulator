/**
 * 页面主动发起业务的全局下行投递路由模式（仅作用于当前浏览器会话，互不影响其他同事，
 * 也不影响本机程序直连 /exchange/inbound 时的自动血缘染色）。
 *
 * - AUTO（默认）：遵循四级智能分流（票据认领 → 血缘染色 → 报文/业务分流规则 → 渠道/全局默认）。
 * - DEFAULT_CHANNEL：对所有同源 /api/** 写请求自动附加 X-Sim-Downlink-Route-Mode: DEFAULT_CHANNEL，
 *   后端跳过个人工作站血缘染色，并将本次产生的下行任务强制路由至渠道专属或全局默认回调地址。
 */

export const UI_ROUTE_MODES = Object.freeze({
  AUTO: "AUTO",
  DEFAULT_CHANNEL: "DEFAULT_CHANNEL",
});

export const UI_ROUTE_MODE_STORAGE_KEY = "billSim.uiDownlinkRouteMode";
export const UI_ROUTE_MODE_HEADER = "X-Sim-Downlink-Route-Mode";
export const UI_ROUTE_MODE_EVENT = "billSim:uiDownlinkRouteModeChange";

const MUTATING_METHODS = new Set(["POST", "PUT", "PATCH", "DELETE"]);
const INTERCEPTOR_MARK = "__billSimUiRouteModeFetchInstalled";

export function normalizeUiDownlinkRouteMode(raw) {
  const clean = String(raw ?? "").trim().toUpperCase();
  return clean === UI_ROUTE_MODES.DEFAULT_CHANNEL
    ? UI_ROUTE_MODES.DEFAULT_CHANNEL
    : UI_ROUTE_MODES.AUTO;
}

export function getUiDownlinkRouteMode(storage = null) {
  const store = storage ?? (typeof window !== "undefined" ? window.localStorage : null);
  if (!store) return UI_ROUTE_MODES.AUTO;
  try {
    return normalizeUiDownlinkRouteMode(store.getItem(UI_ROUTE_MODE_STORAGE_KEY));
  } catch {
    return UI_ROUTE_MODES.AUTO;
  }
}

export function setUiDownlinkRouteMode(mode, { storage = null, eventTarget = null } = {}) {
  const normalized = normalizeUiDownlinkRouteMode(mode);
  const store = storage ?? (typeof window !== "undefined" ? window.localStorage : null);
  if (store) {
    try {
      store.setItem(UI_ROUTE_MODE_STORAGE_KEY, normalized);
    } catch {
      // 忽略隐身模式/存储受限
    }
  }
  const target = eventTarget ?? (typeof window !== "undefined" ? window : null);
  if (target && typeof target.dispatchEvent === "function" && typeof CustomEvent === "function") {
    target.dispatchEvent(new CustomEvent(UI_ROUTE_MODE_EVENT, { detail: normalized }));
  }
  return normalized;
}

export function subscribeUiDownlinkRouteMode(listener, eventTarget = null) {
  const target = eventTarget ?? (typeof window !== "undefined" ? window : null);
  if (!target || typeof target.addEventListener !== "function") {
    return () => {};
  }
  const handleCustom = (event) => {
    listener(normalizeUiDownlinkRouteMode(event?.detail));
  };
  const handleStorage = (event) => {
    if (event?.key === UI_ROUTE_MODE_STORAGE_KEY) {
      listener(normalizeUiDownlinkRouteMode(event.newValue));
    }
  };
  target.addEventListener(UI_ROUTE_MODE_EVENT, handleCustom);
  target.addEventListener("storage", handleStorage);
  return () => {
    target.removeEventListener(UI_ROUTE_MODE_EVENT, handleCustom);
    target.removeEventListener("storage", handleStorage);
  };
}

function resolveRequestUrl(input) {
  if (typeof input === "string") return input;
  if (typeof URL !== "undefined" && input instanceof URL) return input.href;
  if (input && typeof input === "object" && typeof input.url === "string") return input.url;
  return "";
}

function resolveRequestMethod(input, init) {
  if (init && init.method) {
    return String(init.method).trim().toUpperCase();
  }
  if (input && typeof input === "object" && typeof input.method === "string") {
    return String(input.method).trim().toUpperCase();
  }
  return "GET";
}

function isSameOriginApiUrl(rawUrl, origin) {
  const urlStr = String(rawUrl ?? "").trim();
  if (!urlStr) return false;
  if (urlStr.startsWith("/api/")) return true;
  if (urlStr.startsWith("//")) return false;
  if (!/^https?:\/\//i.test(urlStr)) return false;
  try {
    const parsed = new URL(urlStr);
    if (!origin) return false;
    return parsed.origin === origin && parsed.pathname.startsWith("/api/");
  } catch {
    return false;
  }
}

export function shouldAttachRouteModeHeader(input, init = undefined, options = {}) {
  const mode = normalizeUiDownlinkRouteMode(
    options.mode !== undefined ? options.mode : getUiDownlinkRouteMode(),
  );
  if (mode !== UI_ROUTE_MODES.DEFAULT_CHANNEL) {
    return false;
  }
  const method = resolveRequestMethod(input, init);
  if (!MUTATING_METHODS.has(method)) {
    return false;
  }
  const origin =
    options.origin !== undefined
      ? options.origin
      : typeof window !== "undefined" && window.location
        ? window.location.origin
        : "";
  return isSameOriginApiUrl(resolveRequestUrl(input), origin);
}

function hasExplicitHeader(headersInit, headerName) {
  if (!headersInit) return false;
  const target = headerName.toLowerCase();
  if (typeof Headers !== "undefined" && headersInit instanceof Headers) {
    return headersInit.has(headerName);
  }
  if (Array.isArray(headersInit)) {
    return headersInit.some(
      (entry) => Array.isArray(entry) && String(entry[0] ?? "").toLowerCase() === target,
    );
  }
  if (typeof headersInit === "object") {
    return Object.keys(headersInit).some((key) => key.toLowerCase() === target);
  }
  return false;
}

/**
 * 在不修改调用方入参对象的前提下，为符合条件的 fetch 参数附加 X-Sim-Downlink-Route-Mode 请求头。
 */
export function attachRouteModeHeaderToFetchArgs(input, init = undefined, options = {}) {
  if (!shouldAttachRouteModeHeader(input, init, options)) {
    return [input, init];
  }
  const isRequestObj = typeof Request !== "undefined" && input instanceof Request;
  const existingHeaders = init?.headers ?? (isRequestObj ? input.headers : undefined);
  if (hasExplicitHeader(existingHeaders, UI_ROUTE_MODE_HEADER)) {
    return [input, init];
  }

  if (typeof Headers !== "undefined") {
    const merged = new Headers(existingHeaders || undefined);
    merged.set(UI_ROUTE_MODE_HEADER, UI_ROUTE_MODES.DEFAULT_CHANNEL);
    if (isRequestObj && !init) {
      return [new Request(input, { headers: merged }), undefined];
    }
    return [input, { ...(init || {}), headers: merged }];
  }

  const plainHeaders =
    existingHeaders && typeof existingHeaders === "object" && !Array.isArray(existingHeaders)
      ? { ...existingHeaders }
      : {};
  plainHeaders[UI_ROUTE_MODE_HEADER] = UI_ROUTE_MODES.DEFAULT_CHANNEL;
  return [input, { ...(init || {}), headers: plainHeaders }];
}

/**
 * 全局幂等安装 fetch 拦截器，覆盖全站原生 fetch 与封装的 fetchJson 写请求。
 */
export function installUiRouteModeFetchInterceptor(targetGlobal = null, options = {}) {
  const host = targetGlobal ?? (typeof window !== "undefined" ? window : globalThis);
  if (!host || typeof host.fetch !== "function") {
    return () => {};
  }
  if (host.fetch[INTERCEPTOR_MARK]) {
    return () => {};
  }
  const originalFetch = host.fetch.bind(host);
  const wrappedFetch = function billSimRouteModeFetch(input, init) {
    const [nextInput, nextInit] = attachRouteModeHeaderToFetchArgs(input, init, {
      mode: options.getMode ? options.getMode() : undefined,
      origin: options.origin,
    });
    return originalFetch(nextInput, nextInit);
  };
  wrappedFetch[INTERCEPTOR_MARK] = true;
  host.fetch = wrappedFetch;
  return () => {
    if (host.fetch === wrappedFetch) {
      host.fetch = originalFetch;
    }
  };
}
