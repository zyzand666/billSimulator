import test from "node:test";
import assert from "node:assert/strict";
import {
  UI_ROUTE_MODES,
  UI_ROUTE_MODE_HEADER,
  UI_ROUTE_MODE_STORAGE_KEY,
  attachRouteModeHeaderToFetchArgs,
  getUiDownlinkRouteMode,
  installUiRouteModeFetchInterceptor,
  normalizeUiDownlinkRouteMode,
  setUiDownlinkRouteMode,
  shouldAttachRouteModeHeader,
  subscribeUiDownlinkRouteMode,
} from "../uiRouteMode.js";
import {
  ROUTE_MATCH_FULL_LABELS,
  ROUTE_MATCH_SHORT_LABELS,
  ROUTE_MATCH_TYPE_OPTIONS,
  formatCompactDeliveryTarget,
  routeMatchPillClass,
} from "../downlinkRouting.js";

function createMemoryStorage() {
  const store = new Map();
  return {
    getItem: (key) => (store.has(key) ? store.get(key) : null),
    setItem: (key, val) => store.set(key, String(val)),
    removeItem: (key) => store.delete(key),
  };
}

test("uiRouteMode: normalizes, persists, and notifies subscribers", () => {
  const storage = createMemoryStorage();
  const target = new EventTarget();
  const observed = [];

  assert.equal(getUiDownlinkRouteMode(storage), UI_ROUTE_MODES.AUTO);
  assert.equal(normalizeUiDownlinkRouteMode("default_channel"), UI_ROUTE_MODES.DEFAULT_CHANNEL);
  assert.equal(normalizeUiDownlinkRouteMode("unknown"), UI_ROUTE_MODES.AUTO);

  const off = subscribeUiDownlinkRouteMode((mode) => observed.push(mode), target);
  setUiDownlinkRouteMode(UI_ROUTE_MODES.DEFAULT_CHANNEL, { storage, eventTarget: target });
  assert.equal(storage.getItem(UI_ROUTE_MODE_STORAGE_KEY), "DEFAULT_CHANNEL");
  assert.equal(getUiDownlinkRouteMode(storage), UI_ROUTE_MODES.DEFAULT_CHANNEL);

  setUiDownlinkRouteMode(UI_ROUTE_MODES.AUTO, { storage, eventTarget: target });
  assert.equal(getUiDownlinkRouteMode(storage), UI_ROUTE_MODES.AUTO);
  off();

  setUiDownlinkRouteMode(UI_ROUTE_MODES.DEFAULT_CHANNEL, { storage, eventTarget: target });
  assert.deepEqual(observed, [UI_ROUTE_MODES.DEFAULT_CHANNEL, UI_ROUTE_MODES.AUTO]);
});

test("uiRouteMode: only attaches header for same-origin /api/** mutating requests in DEFAULT_CHANNEL mode", () => {
  const opts = { mode: UI_ROUTE_MODES.DEFAULT_CHANNEL, origin: "http://localhost:8080" };

  assert.equal(shouldAttachRouteModeHeader("/api/business-initiation", { method: "POST" }, opts), true);
  assert.equal(shouldAttachRouteModeHeader("/api/trade/quotes", { method: "put" }, opts), true);
  assert.equal(shouldAttachRouteModeHeader("/api/downlinks/1", { method: "DELETE" }, opts), true);
  assert.equal(shouldAttachRouteModeHeader("/api/public-control/messages", { method: "PATCH" }, opts), true);
  assert.equal(
    shouldAttachRouteModeHeader("http://localhost:8080/api/public-control/messages", { method: "POST" }, opts),
    true,
  );
  assert.equal(
    shouldAttachRouteModeHeader(new URL("http://localhost:8080/api/business-initiation"), { method: "POST" }, opts),
    true,
  );

  // Non-mutating, non-/api, cross-origin, or AUTO mode must NOT attach header
  assert.equal(shouldAttachRouteModeHeader("/api/messages", { method: "GET" }, opts), false);
  assert.equal(shouldAttachRouteModeHeader("/api/messages", undefined, opts), false);
  assert.equal(shouldAttachRouteModeHeader("/exchange/inbound", { method: "POST" }, opts), false);
  assert.equal(
    shouldAttachRouteModeHeader("http://other-host:8080/api/business-initiation", { method: "POST" }, opts),
    false,
  );
  assert.equal(
    shouldAttachRouteModeHeader("/api/business-initiation", { method: "POST" }, {
      mode: UI_ROUTE_MODES.AUTO,
      origin: "http://localhost:8080",
    }),
    false,
  );
});

test("uiRouteMode: attachRouteModeHeaderToFetchArgs preserves caller headers and never mutates init", () => {
  const opts = { mode: UI_ROUTE_MODES.DEFAULT_CHANNEL, origin: "http://localhost:8080" };
  const originalHeaders = { "Content-Type": "application/json" };
  const originalInit = { method: "POST", headers: originalHeaders, body: "{}" };

  const [nextInput, nextInit] = attachRouteModeHeaderToFetchArgs(
    "/api/business-initiation",
    originalInit,
    opts,
  );
  assert.equal(nextInput, "/api/business-initiation");
  assert.equal(nextInit.headers.get("Content-Type"), "application/json");
  assert.equal(nextInit.headers.get(UI_ROUTE_MODE_HEADER), "DEFAULT_CHANNEL");
  assert.equal(originalHeaders[UI_ROUTE_MODE_HEADER], undefined);

  // Respects explicit caller override header
  const explicitInit = {
    method: "POST",
    headers: { [UI_ROUTE_MODE_HEADER]: "AUTO" },
  };
  const [, untouchedInit] = attachRouteModeHeaderToFetchArgs(
    "/api/business-initiation",
    explicitInit,
    opts,
  );
  assert.equal(untouchedInit, explicitInit);

  // Supports Request objects
  const req = new Request("http://localhost:8080/api/public-control/messages", {
    method: "POST",
    headers: { "X-Custom": "1" },
  });
  const [nextReq, nextReqInit] = attachRouteModeHeaderToFetchArgs(req, undefined, opts);
  assert.ok(nextReq instanceof Request);
  assert.equal(nextReqInit, undefined);
  assert.equal(nextReq.headers.get("X-Custom"), "1");
  assert.equal(nextReq.headers.get(UI_ROUTE_MODE_HEADER), "DEFAULT_CHANNEL");
});

test("uiRouteMode: global fetch interceptor installs idempotently and injects header dynamically", async () => {
  let currentMode = UI_ROUTE_MODES.AUTO;
  const calls = [];
  const fakeGlobal = {
    fetch: async (input, init) => {
      calls.push({ input, init });
      return { ok: true };
    },
  };

  const uninstall = installUiRouteModeFetchInterceptor(fakeGlobal, {
    getMode: () => currentMode,
    origin: "http://localhost:8080",
  });
  // Second install must be a no-op
  installUiRouteModeFetchInterceptor(fakeGlobal, {
    getMode: () => currentMode,
    origin: "http://localhost:8080",
  });

  await fakeGlobal.fetch("/api/business-initiation", { method: "POST" });
  currentMode = UI_ROUTE_MODES.DEFAULT_CHANNEL;
  await fakeGlobal.fetch("/api/business-initiation", { method: "POST" });
  await fakeGlobal.fetch("/api/messages", { method: "GET" });

  assert.equal(calls.length, 3);
  assert.equal(calls[0].init?.headers, undefined);
  assert.equal(calls[1].init?.headers?.get(UI_ROUTE_MODE_HEADER), "DEFAULT_CHANNEL");
  assert.equal(calls[2].init?.headers, undefined);

  uninstall();
  await fakeGlobal.fetch("/api/business-initiation", { method: "POST" });
  assert.equal(calls[3].init?.headers, undefined);
});

test("downlinkRouting: UI_DEFAULT_CHANNEL badge and compact target formatting", () => {
  assert.ok(ROUTE_MATCH_TYPE_OPTIONS.some((o) => o.value === "UI_DEFAULT_CHANNEL"));
  assert.equal(ROUTE_MATCH_SHORT_LABELS.UI_DEFAULT_CHANNEL, "默认渠道");
  assert.equal(ROUTE_MATCH_FULL_LABELS.UI_DEFAULT_CHANNEL, "页面指定默认渠道");
  assert.equal(routeMatchPillClass("UI_DEFAULT_CHANNEL"), "is-blue");

  const summary = formatCompactDeliveryTarget({
    endpointUrl: "http://channel-a-default.local:9000/cb",
    routeMatchType: "UI_DEFAULT_CHANNEL",
    routeMatchLabel: "🌐 页面指定默认渠道 (100000)",
  });
  assert.equal(summary.tone, "is-blue");
  assert.match(summary.text, /默认渠道/);
  assert.match(summary.tooltip, /页面指定默认渠道/);
});
