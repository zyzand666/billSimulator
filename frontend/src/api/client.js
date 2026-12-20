/**
 * 零依赖统一前端 HTTP 客户端。
 *
 * - 安全解析 JSON（遇到非 JSON 响应如 502 HTML 时不抛 SyntaxError，而是提取可读错误信息）；
 * - 统一透传 AbortSignal 并支持可选超时；
 * - 对相同 URL 的并发 GET 请求做在途去重（in-flight deduplication），避免重复打穿后端。
 */

const inFlightGets = new Map();

export class HttpError extends Error {
  constructor(message, { status = null, url = "", body = null, code = null } = {}) {
    super(message);
    this.name = "HttpError";
    this.status = status;
    this.loadStatus = status;
    this.url = url;
    this.loadUrl = url;
    this.body = body;
    this.payload = body;
    this.code = code;
  }
}

export async function parseJsonSafe(response) {
  const text = await response.text();
  if (!text) return null;
  try {
    return JSON.parse(text);
  } catch {
    return { _rawText: text };
  }
}

function buildErrorMessage(body, status, includeCode = false) {
  let base = status ? `HTTP ${status}` : "网络请求失败";
  let code = null;
  if (body && typeof body === "object") {
    code = body.code || body.errorCode || null;
    const candidate =
      body.message || body.errorMessage || body.error || body.summary || body.detail;
    if (candidate && typeof candidate === "string") {
      base = candidate;
    }
  }
  if (includeCode && code) {
    return `[${code}] ${base}`;
  }
  return base;
}

/**
 * 发起 JSON HTTP 请求并在非 2xx 时抛出带 status/url/body 的 HttpError。
 *
 * @param {string} url 请求地址。
 * @param {RequestInit & { timeoutMs?: number, dedupe?: boolean }} [options] 请求选项。
 * @returns {Promise<any>} 解析后的 JSON 数据。
 */
export async function fetchJson(url, options = {}) {
  const {
    timeoutMs = 0,
    dedupe = false,
    includeCode = false,
    signal: externalSignal,
    ...init
  } = options;
  const method = String(init.method || "GET").toUpperCase();
  const canDedupe = dedupe && method === "GET" && !externalSignal && !timeoutMs;

  if (canDedupe && inFlightGets.has(url)) {
    return inFlightGets.get(url);
  }

  const execute = async () => {
    let controller = null;
    let timeoutId = null;
    let effectiveSignal = externalSignal;

    if (timeoutMs > 0) {
      controller = new AbortController();
      effectiveSignal = controller.signal;
      if (externalSignal) {
        if (externalSignal.aborted) {
          controller.abort(externalSignal.reason);
        } else {
          externalSignal.addEventListener("abort", () => controller.abort(externalSignal.reason), {
            once: true,
          });
        }
      }
      timeoutId = window.setTimeout(() => controller.abort(), timeoutMs);
    }

    try {
      const headers =
        init.body && typeof init.body === "string"
          ? { "Content-Type": "application/json", ...(init.headers || {}) }
          : init.headers;
      const response = await fetch(url, {
        ...init,
        headers,
        signal: effectiveSignal,
      });
      const body = await parseJsonSafe(response);
      if (!response.ok) {
        const code = body && typeof body === "object" ? body.code || body.errorCode || null : null;
        throw new HttpError(buildErrorMessage(body, response.status, includeCode), {
          status: response.status,
          url,
          body,
          code,
        });
      }
      return body;
    } finally {
      if (timeoutId !== null) {
        window.clearTimeout(timeoutId);
      }
    }
  };

  const promise = execute();
  if (canDedupe) {
    inFlightGets.set(url, promise);
    promise.finally(() => {
      if (inFlightGets.get(url) === promise) {
        inFlightGets.delete(url);
      }
    });
  }
  return promise;
}

/**
 * 并行解析一组 fetch Response 的 JSON 内容（避免循环中串行 await 击穿 React 18 自动批处理）。
 *
 * @param {Array<Response|null|undefined>} responses 响应数组。
 * @returns {Promise<Array<any>>} 与入参一一对应的解析结果，非 ok 或空响应返回 null。
 */
export function parseResponsesParallel(responses) {
  return Promise.all(
    responses.map((res) => (res && res.ok ? parseJsonSafe(res) : Promise.resolve(null))),
  );
}

/**
 * 浅比较两个扁平键值对象是否一致，用于静默轮询跳过无变化时的无效 setState。
 */
export function shallowEqualRecord(left, right) {
  if (left === right) return true;
  if (!left || !right || typeof left !== "object" || typeof right !== "object") {
    return false;
  }
  const leftKeys = Object.keys(left);
  const rightKeys = Object.keys(right);
  if (leftKeys.length !== rightKeys.length) return false;
  for (let i = 0; i < leftKeys.length; i += 1) {
    const key = leftKeys[i];
    if (left[key] !== right[key]) return false;
  }
  return true;
}
