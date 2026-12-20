import test from "node:test";
import assert from "node:assert/strict";
import {
  NOTICE_TONES,
  NOTICE_VARIANTS,
  enqueueNotice,
  extractCpesCodeFromMessage,
  inferNoticeMeta,
  normalizeNoticeTone,
} from "../noticeClassifier.js";

test("noticeClassifier: infers four financial tones accurately", () => {
  assert.equal(normalizeNoticeTone(null, "已复制报文号"), NOTICE_TONES.SUCCESS);
  assert.equal(normalizeNoticeTone(null, "营业日期已更新"), NOTICE_TONES.SUCCESS);
  assert.equal(
    normalizeNoticeTone(null, "报文发起时间窗口已保存：日间 08:00-23:58，结算截止 23:58"),
    NOTICE_TONES.SUCCESS,
  );
  assert.equal(normalizeNoticeTone(null, "数字证书绑定门禁已设置为开启"), NOTICE_TONES.SUCCESS);
  assert.equal(normalizeNoticeTone(null, "日终自动批处理已开启"), NOTICE_TONES.SUCCESS);
  assert.equal(normalizeNoticeTone(null, "已紧急熔断全部活跃混沌规则"), NOTICE_TONES.SUCCESS);
  assert.equal(
    normalizeNoticeTone(null, "表格数据字号已设置为 13px（仅当前浏览器生效）"),
    NOTICE_TONES.SUCCESS,
  );
  assert.equal(normalizeNoticeTone(null, "任务 123 已取消"), NOTICE_TONES.SUCCESS);
  assert.equal(normalizeNoticeTone(null, "系统处于日终阶段，部分业务受限"), NOTICE_TONES.WARN);
  assert.equal(normalizeNoticeTone(null, "票交所业务日期尚未加载，请稍后重试"), NOTICE_TONES.WARN);
  assert.equal(normalizeNoticeTone(null, "已强制退出渠道 100000"), NOTICE_TONES.WARN);
  assert.equal(normalizeNoticeTone(null, "入站校验失败：R0O100001 票据状态冲突"), NOTICE_TONES.ERROR);
  assert.equal(normalizeNoticeTone(null, "随机金额区间不合法：最小金额需 ≥ 1 元"), NOTICE_TONES.ERROR);
  assert.equal(normalizeNoticeTone(null, "HTTP 500 服务内部异常"), NOTICE_TONES.ERROR);
  assert.equal(normalizeNoticeTone(null, "正在查询最新状态"), NOTICE_TONES.INFO);
  assert.equal(normalizeNoticeTone("warn", "已保存"), NOTICE_TONES.WARN);
});

test("noticeClassifier: Scheme C splits light pills from rich structured cards", () => {
  // 轻操作短文案 → pill 紧凑胶囊
  const lightSuccess = inferNoticeMeta("已复制报文编号");
  assert.equal(lightSuccess.tone, NOTICE_TONES.SUCCESS);
  assert.equal(lightSuccess.variant, NOTICE_VARIANTS.PILL);
  assert.equal(lightSuccess.title, "");
  assert.equal(lightSuccess.durationMs, 3200);

  // 长业务回执 / 含 30 位票据包号 → 自动升格 card 富卡片
  const richReceipt = inferNoticeMeta(
    "三合一出票成功：票据包号 510000000000120261214000000010 已登记并完成承兑收票",
  );
  assert.equal(richReceipt.tone, NOTICE_TONES.SUCCESS);
  assert.equal(richReceipt.variant, NOTICE_VARIANTS.CARD);
  assert.equal(richReceipt.title, "操作完成");
  assert.equal(richReceipt.durationMs, 4600);

  // 警告与报错 → 始终升格 card，并自动提取 9 位 CPES 处理码到标题
  const errorWithCode = inferNoticeMeta("入站校验失败 [R0O100001]：票据处理中");
  assert.equal(errorWithCode.tone, NOTICE_TONES.ERROR);
  assert.equal(errorWithCode.variant, NOTICE_VARIANTS.CARD);
  assert.equal(errorWithCode.title, "操作失败 · R0O100001");
  assert.equal(errorWithCode.durationMs, 8500);
  assert.equal(extractCpesCodeFromMessage(errorWithCode.message), "R0O100001");

  // 显式参数覆盖（如 sticky / variant / title / durationMs）
  const custom = inferNoticeMeta("自定义提醒", {
    tone: "info",
    title: "发起去向已切换",
    sticky: true,
  });
  assert.equal(custom.variant, NOTICE_VARIANTS.CARD);
  assert.equal(custom.title, "发起去向已切换");
  assert.equal(custom.durationMs, 0);
});

test("noticeClassifier: enqueueNotice preserves high-priority error/sticky notices under burst", () => {
  const errCard = {
    id: 1,
    ...inferNoticeMeta("入站校验失败 [R0O100001]：票据状态冲突"),
    pageId: "messages",
    createdAt: 100,
    updatedAt: 100,
  };
  let queue = enqueueNotice([], errCard, 3);
  queue = enqueueNotice(queue, {
    id: 2,
    ...inferNoticeMeta("已复制报文编号 1"),
    pageId: "messages",
    createdAt: 101,
    updatedAt: 101,
  }, 3);
  queue = enqueueNotice(queue, {
    id: 3,
    ...inferNoticeMeta("已复制报文编号 2"),
    pageId: "messages",
    createdAt: 102,
    updatedAt: 102,
  }, 3);
  // 第 4 条轻胶囊入队时，应淘汰最旧的轻胶囊（id=2），保留 error 卡片（id=1）
  queue = enqueueNotice(queue, {
    id: 4,
    ...inferNoticeMeta("已复制报文编号 3"),
    pageId: "messages",
    createdAt: 103,
    updatedAt: 103,
  }, 3);
  assert.equal(queue.length, 3);
  assert.deepEqual(
    queue.map((item) => item.id),
    [4, 3, 1],
  );

  // 同文案重复触发：保持原 id 并顶置刷新 updatedAt
  queue = enqueueNotice(queue, {
    id: 5,
    ...inferNoticeMeta("入站校验失败 [R0O100001]：票据状态冲突"),
    pageId: "messages",
    createdAt: 200,
    updatedAt: 200,
  }, 3);
  assert.equal(queue.length, 3);
  assert.equal(queue[0].id, 1);
  assert.equal(queue[0].updatedAt, 200);
});
