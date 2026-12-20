/**
 * 拆票说明推导的离线校验脚本。
 *
 * <p>直接复用前端 `buildSplitSteps`，用与数据库无关的合成票据和报文验证：
 * 1. 剩余包拆出子票时给出“由原区间拆出子票 + 剩余区间”；
 * 2. 子票由父区间拆出时给出“由父区间拆出本子票”；
 * 3. 父票据信息缺失时回退到触发报文自身的更宽区间；
 * 4. 覆盖整笔区间的报文不会被误标为拆票；
 * 5. 追索部分清偿形成拆票同样按“子票起始序号 → 本票据截止序号”说明来源。
 *
 * 运行：`node tools/verify_split_notes.mjs`
 */

import assert from "node:assert/strict";
import { buildSplitSteps, resolveSplitSourceRange } from "../frontend/src/utils/splitSteps.js";

/**
 * 构造报文记录。
 *
 * @param {number} id 报文主键。
 * @param {string} subrange 报文子票区间。
 * @param {number|null} businessCaseId 业务案例主键。
 * @returns {object} 报文记录。
 */
function message(id, subrange, businessCaseId = null) {
  return {
    id,
    businessSubrange: subrange,
    businessCaseId,
    messageCode: "NES.999.001",
  };
}

/**
 * 构造票据记录。
 *
 * @param {object} overrides 需要覆盖的票据字段。
 * @returns {object} 票据记录。
 */
function bill(overrides) {
  return {
    id: 1,
    parentBillId: null,
    parentRangeEndNo: null,
    splitBusinessCaseId: null,
    rangeStartNo: null,
    rangeEndNo: null,
    ...overrides,
  };
}

const cases = [
  {
    name: "剩余包：60001,100000 拆出 50001,60000",
    bill: bill({ rangeStartNo: 60001, rangeEndNo: 100000 }),
    conversation: [
      message(1, "000000000001,000000100000", 1),
      message(2, "000000050001,000000060000", 8),
    ],
    expected: {
      2: "拆票发生在此步骤：由 50001,100000 拆出子票 50001,60000，剩余 60001,100000",
    },
  },
  {
    name: "剩余包：45001,50000 的解质押拆出 40001,45000",
    bill: bill({ rangeStartNo: 45001, rangeEndNo: 50000 }),
    conversation: [
      message(1, "000000000001,000000100000", 1),
      message(2, "000000040001,000000045000", 7),
    ],
    expected: {
      2: "拆票发生在此步骤：由 40001,50000 拆出子票 40001,45000，剩余 45001,50000",
    },
  },
  {
    name: "子票：质押申请拆出 45001,50000",
    bill: bill({
      rangeStartNo: 45001,
      rangeEndNo: 50000,
      parentBillId: 1,
      parentRangeEndNo: 100000,
      splitBusinessCaseId: 6,
    }),
    conversation: [
      message(3, "000000040001,000000050000", 6),
      message(4, "000000040001,000000050000", 6),
    ],
    expected: { 3: "拆票发生在此步骤：由 45001,100000 拆出本子票 45001,50000" },
  },
  {
    name: "子票无父区间信息时回退到触发报文区间",
    bill: bill({
      rangeStartNo: 1,
      rangeEndNo: 30000,
      splitBusinessCaseId: 4,
    }),
    conversation: [message(5, "000000000001,000000100000", 4)],
    expected: { 5: "拆票发生在此步骤：由 1,100000 拆出本子票 1,30000" },
  },
  {
    name: "覆盖整笔区间的报文不算拆票",
    bill: bill({ rangeStartNo: 1, rangeEndNo: 100000 }),
    conversation: [message(6, "000000000001,000000100000", 1)],
    expected: {},
  },
  {
    name: "追索部分清偿拆票按同一口径说明来源",
    bill: bill({ rangeStartNo: 101, rangeEndNo: 50000 }),
    conversation: [message(7, "000000000001,000000000100", 9)],
    expected: {
      7: "拆票发生在此步骤：由 1,50000 拆出子票 1,100，剩余 101,50000",
    },
  },
];

let failed = 0;
for (const item of cases) {
  const steps = buildSplitSteps(
    item.bill,
    item.conversation,
    resolveSplitSourceRange(item.bill),
  );
  const actual = {};
  for (const [id, step] of steps.entries()) {
    actual[id] = step.note;
  }
  try {
    assert.deepEqual(actual, item.expected);
    console.log(`PASS ${item.name}`);
  } catch (error) {
    failed += 1;
    console.error(`FAIL ${item.name}`);
    console.error("  expected:", item.expected);
    console.error("  actual  :", actual);
  }
}

if (failed > 0) {
  console.error(`\n${failed} 个拆票说明用例未通过`);
  process.exit(1);
}
console.log(`\n全部 ${cases.length} 个拆票说明用例通过`);
