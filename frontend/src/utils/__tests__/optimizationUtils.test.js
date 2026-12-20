import test from "node:test";
import assert from "node:assert/strict";
import { HttpError, parseResponsesParallel, shallowEqualRecord } from "../../api/client.js";
import { daysBetween, formatDateValue } from "../dates.js";
import { APP_EVENTS, emitAppEvent, onAppEvent } from "../eventBus.js";
import { ellipsizeByUnits, measureVisualUnits } from "../svgText.js";
import { decodeCpesPrcCd, interpretXmlSemantic } from "../../constants/cpesXmlSemantics.js";

test("dates: daysBetween computes CPES day count with minDays floor", () => {
  assert.equal(daysBetween("2026-12-01", "2026-12-11"), 10);
  assert.equal(daysBetween("2026-12-11", "2026-12-11"), 1);
  assert.equal(daysBetween("2026-12-11", "2026-12-01", 0), 0);
  assert.equal(daysBetween("", "2026-12-11"), null);
  assert.equal(daysBetween("invalid", "2026-12-11"), null);
});

test("dates: formatDateValue normalizes compact and ISO dates", () => {
  assert.equal(formatDateValue("20261210"), "2026-12-10");
  assert.equal(formatDateValue("2026-12-10T14:30:00"), "2026-12-10");
  assert.equal(formatDateValue(null), "-");
  assert.equal(formatDateValue("", "—"), "—");
});

test("svgText: measureVisualUnits and ellipsizeByUnits handle CJK + ASCII widths", () => {
  assert.ok(measureVisualUnits("中文") > measureVisualUnits("AB"));
  assert.equal(ellipsizeByUnits("短文本", 10), "短文本");
  const truncated = ellipsizeByUnits("中国人民银行上海票据交易所测试机构", 6);
  assert.ok(truncated.endsWith("…"));
  assert.ok(truncated.length < 10);
});

test("client: shallowEqualRecord skips no-op polling commits", () => {
  assert.equal(shallowEqualRecord({ a: 1, b: "x" }, { a: 1, b: "x" }), true);
  assert.equal(shallowEqualRecord({ a: 1, b: "x" }, { a: 2, b: "x" }), false);
  assert.equal(shallowEqualRecord({ a: 1 }, { a: 1, b: 2 }), false);
  assert.equal(shallowEqualRecord(null, {}), false);
});

test("client: parseResponsesParallel parses valid responses and returns null for non-ok", async () => {
  const okRes = { ok: true, text: async () => JSON.stringify({ total: 42 }) };
  const badRes = { ok: false, text: async () => "502 Bad Gateway" };
  const emptyRes = { ok: true, text: async () => "" };
  const results = await parseResponsesParallel([okRes, badRes, null, emptyRes]);
  assert.deepEqual(results, [{ total: 42 }, null, null, null]);
});

test("client: HttpError retains status, code, url and body", () => {
  const err = new HttpError("失败", { status: 422, url: "/api/test", code: "E01", body: { x: 1 } });
  assert.equal(err.status, 422);
  assert.equal(err.loadStatus, 422);
  assert.equal(err.code, "E01");
  assert.deepEqual(err.payload, { x: 1 });
});

test("eventBus: onAppEvent subscribes, receives detail and unsubscribes cleanly", () => {
  const received = [];
  const off = onAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, (val) => received.push(val));
  emitAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, 99);
  off();
  emitAppEvent(APP_EVENTS.MESSAGE_TOTAL_SYNC, 100);
  assert.deepEqual(received, [99]);
});

test("cpesXmlSemantics: Appendix 5 9-digit PrcCd decoding for success and business errors", () => {
  assert.match(decodeCpesPrcCd("R0I000000"), /处理成功.*登记系统.*公共节点/);
  assert.match(decodeCpesPrcCd("E0I000000"), /处理成功.*交易系统.*公共节点/);
  assert.match(decodeCpesPrcCd("F2I000000"), /处理成功.*服务前置.*前置节点/);
  assert.match(decodeCpesPrcCd("F0I002000"), /处理成功.*PKM\.002.*服务前置.*公共节点/);
  assert.match(decodeCpesPrcCd("R0O100001"), /业务错误.*失败\(1\).*板块 00 \/ 序号 001/);
  assert.match(decodeCpesPrcCd("F0O100001"), /业务错误.*失败\(1\).*服务前置.*板块 00 \/ 序号 001/);
  assert.match(decodeCpesPrcCd("R1O1AB003"), /业务错误.*失败\(1\).*板块 AB \/ 序号 003/);
  const sem = interpretXmlSemantic("PrcCd", "R0I000000");
  assert.match(sem.valueHint, /处理成功/);
  assert.match(sem.desc, /R0I000000/);
  assert.match(sem.desc, /F0I002000/);
});
