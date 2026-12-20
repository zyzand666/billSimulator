import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  CHAOS_SCENARIOS,
  buildConfigForFault,
  buildHumanSummary,
  describeFaultAction,
  describeTargetScope,
  formatDurationHuman,
  formatRemaining,
  matchesScenarioQuery,
  mergeScenariosWithPresets,
  toggleMessageTag,
} from "../../constants/chaosScenarios.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PAGE_PATH = path.resolve(__dirname, "../../pages/ChaosStudioPage.jsx");

test("CHAOS_SCENARIOS 覆盖全部 7 类混沌故障且与后端 6 个预置剧本无损合并", () => {
  assert.equal(CHAOS_SCENARIOS.length, 7);
  const faultTypes = new Set(CHAOS_SCENARIOS.map((s) => s.faultType));
  for (const ft of [
    "DELAY",
    "REORDER",
    "DUPLICATE",
    "DROP_OR_FAIL",
    "CHANNEL_STRIKE",
    "GHOST_TIMEOUT",
    "FORCE_REJECT",
  ]) {
    assert.ok(faultTypes.has(ft), `应包含故障类型 ${ft}`);
  }

  const merged = mergeScenariosWithPresets([
    {
      presetCode: "DUPLICATE_STORM_3X",
      messageCodePattern: "CIM.004.*",
      ttlSeconds: 600,
      maxHits: 12,
      config: { repeatCount: 4, intervalMs: 150 },
    },
  ]);
  assert.equal(merged.length, 7);
  const dup = merged.find((s) => s.presetCode === "DUPLICATE_STORM_3X");
  assert.equal(dup.defaultPattern, "CIM.004.*");
  assert.equal(dup.defaultTtl, 600);
  assert.equal(dup.defaultMaxHits, 12);
  assert.equal(dup.intensities.standard.config.repeatCount, 4);
  const delay = merged.find((s) => s.faultType === "DELAY");
  assert.ok(delay, "合并后应保留前端弱网高延迟剧本");
});

test("意图分类与关键词搜索支持中文场景词及去点报文号", () => {
  const dup = CHAOS_SCENARIOS.find((s) => s.faultType === "DUPLICATE");
  const ghost = CHAOS_SCENARIOS.find((s) => s.faultType === "GHOST_TIMEOUT");
  const strike = CHAOS_SCENARIOS.find((s) => s.faultType === "CHANNEL_STRIKE");

  assert.equal(matchesScenarioQuery(dup, "idempotent", "防重"), true);
  assert.equal(matchesScenarioQuery(dup, "idempotent", "cim004"), true);
  assert.equal(matchesScenarioQuery(dup, "network", "防重"), false);
  assert.equal(matchesScenarioQuery(ghost, "ALL", "504"), true);
  assert.equal(matchesScenarioQuery(ghost, "inbound", "补单"), true);
  assert.equal(matchesScenarioQuery(strike, "strike", "ccm007"), true);
});

test("buildConfigForFault 为全部 7 类故障生成精确后端契约结构", () => {
  assert.deepEqual(
    buildConfigForFault("DELAY", { minDelayMs: "500", maxDelayMs: "1500" }),
    { minDelayMs: 500, maxDelayMs: 1500 },
  );
  assert.deepEqual(
    buildConfigForFault("REORDER", {
      holdMessageCodes: "CIM.004.*, CAS.001.*",
      holdMs: "4500",
    }),
    { holdMessageCodes: ["CIM.004.*", "CAS.001.*"], holdMs: 4500 },
  );
  assert.deepEqual(
    buildConfigForFault("DUPLICATE", { repeatCount: "3", intervalMs: "200" }),
    { repeatCount: 3, intervalMs: 200 },
  );
  assert.deepEqual(
    buildConfigForFault("DROP_OR_FAIL", { failTimes: "2", httpStatus: "502" }),
    { failTimes: 2, httpStatus: 502 },
  );
  assert.deepEqual(
    buildConfigForFault("CHANNEL_STRIKE", {
      strikeType: "CCM014_FAULT",
      afterHitCount: "2",
    }),
    { strikeType: "CCM014_FAULT", afterHitCount: 2 },
  );
  assert.deepEqual(
    buildConfigForFault("GHOST_TIMEOUT", {
      delayMs: "3000",
      returnHttpStatus: "504",
    }),
    { delayMs: 3000, returnHttpStatus: 504 },
  );
  assert.deepEqual(
    buildConfigForFault("FORCE_REJECT", {
      errorCode: " PE000010 ",
      errorMessage: " 测试拒收 ",
      rejectMode: "HTTP_400",
    }),
    { errorCode: "PE000010", errorMessage: "测试拒收", rejectMode: "HTTP_400" },
  );
});

test("业务报文标签切换与通配符互转行为正确", () => {
  assert.equal(toggleMessageTag("*", "CIM.004.*"), "CIM.004.*");
  assert.equal(
    toggleMessageTag("CIM.004.*", "CAS.001.*"),
    "CIM.004.*,CAS.001.*",
  );
  assert.equal(toggleMessageTag("CIM.004.*,CAS.001.*", "CIM.004.*"), "CAS.001.*");
  assert.equal(toggleMessageTag("CAS.001.*", "CAS.001.*"), "*");
  assert.equal(toggleMessageTag("CIM.004.*", "*"), "*");
});

test("靶标爆炸半径评估与自然语言摘要生成清晰准确", () => {
  const missing = describeTargetScope({});
  assert.equal(missing.ready, false);
  assert.equal(missing.tone, "missing");

  const wsScope = describeTargetScope({
    targetWorkstationId: "7",
    workstations: [{ id: 7, devName: "张三本机" }],
  });
  assert.equal(wsScope.ready, true);
  assert.equal(wsScope.tone, "safe");
  assert.match(wsScope.shortLabel, /张三本机/);

  const chScope = describeTargetScope({
    targetChannelCode: "100001",
    channels: [{ channelCode: "100001", channelName: "联调银行A" }],
  });
  assert.equal(chScope.ready, true);
  assert.equal(chScope.tone, "warn");
  assert.match(chScope.blastText, /渠道级隔离/);

  const pkgScope = describeTargetScope({
    targetPackageNo: "510000202612080000000088201945",
  });
  assert.equal(pkgScope.ready, true);
  assert.equal(pkgScope.tone, "safe");
  assert.match(pkgScope.shortLabel, /88201945/);

  const summary = buildHumanSummary({
    direction: "OUTBOUND",
    faultType: "DUPLICATE",
    config: { repeatCount: 3, intervalMs: 200 },
    messageCodePattern: "CIM.004.*,CAS.001.*",
    ttlSeconds: 300,
    maxHits: 10,
    targetLabel: wsScope.shortLabel,
  });
  assert.match(summary, /5 分钟/);
  assert.match(summary, /张三本机/);
  assert.match(summary, /连续重放 3 次/);
  assert.match(summary, /10 次/);

  for (const sc of CHAOS_SCENARIOS) {
    const desc = describeFaultAction(sc.faultType, sc.intensities.standard.config);
    assert.ok(desc.length > 6, `${sc.faultType} 应生成非空人话动作描述`);
  }
  assert.equal(formatDurationHuman(300), "5 分钟");
  assert.equal(formatDurationHuman(45), "45 秒");
  assert.equal(formatRemaining(125), "02:05");
  assert.equal(formatRemaining(0), "00:00");
});

test("ChaosStudioPage 遵循全站控件规范并保留引导锚点", () => {
  const src = fs.readFileSync(PAGE_PATH, "utf8");
  assert.equal(/<select\b/i.test(src), false, "禁止使用原生 <select>");
  assert.equal(/type=["']date["']/i.test(src), false, "禁止使用原生 date input");
  assert.ok(src.includes("FilterCombobox"), "应使用统一 FilterCombobox");
  assert.ok(src.includes("TimeCell"), "表格时间列应使用统一 TimeCell");
  assert.ok(src.includes('data-guide="chaos-create-form"'), "应保留 chaos-create-form 引导锚点");
  assert.ok(src.includes('data-guide="chaos-presets"'), "应保留 chaos-presets 引导锚点");
  assert.ok(src.includes('data-guide="chaos-global-switch"'), "应保留 chaos-global-switch 引导锚点");
  assert.ok(src.includes('data-guide="chaos-emergency-stop"'), "应保留 chaos-emergency-stop 引导锚点");
});
