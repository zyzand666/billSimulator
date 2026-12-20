import test from "node:test";
import assert from "node:assert/strict";
import {
  buildAnnularSectorPath,
  buildArcPath,
  clampMenuCenter,
  polarToCartesian,
  resolveSectorFromVector,
} from "../radialMenuGeometry.js";
import {
  SPLIT_GOLDEN_PRESETS,
  SPLIT_MAX_PERCENT,
  SPLIT_MIN_PERCENT,
  applyMagneticSplit,
  resolveDefaultRightPage,
} from "../splitWorkspace.js";
import {
  DEMO_STORYBOARDS,
  clampStepIndex,
  resolveStoryboardById,
} from "../../constants/demoStoryboards.js";
import { ENABLE_DEMO_THEATER } from "../../constants/labels.js";

test("radialMenuGeometry: clampMenuCenter keeps pie menu strictly within viewport bounds and centers on tiny viewports", () => {
  const topLeft = clampMenuCenter(10, 20, 120, 1440, 900, 16);
  assert.deepEqual(topLeft, { x: 136, y: 136 });

  const bottomRight = clampMenuCenter(1430, 895, 120, 1440, 900, 16);
  assert.deepEqual(bottomRight, { x: 1304, y: 764 });

  const center = clampMenuCenter(700, 450, 120, 1440, 900, 16);
  assert.deepEqual(center, { x: 700, y: 450 });

  // 视口小于菜单直径时居中而不推出右/下边界
  const tiny = clampMenuCenter(20, 30, 140, 220, 200, 16);
  assert.deepEqual(tiny, { x: 110, y: 100 });
});

test("radialMenuGeometry: resolveSectorFromVector maps 6 clock directions, center deadzone, and outer hover cap", () => {
  // 中心死区
  assert.equal(resolveSectorFromVector(0, 0, 6, 38), -1);
  assert.equal(resolveSectorFromVector(20, 20, 6, 38), -1);

  // 12 点钟 -> 0 号扇区
  assert.equal(resolveSectorFromVector(0, -80, 6, 38), 0);
  // 2 点钟 -> 1 号扇区
  assert.equal(resolveSectorFromVector(70, -40, 6, 38), 1);
  // 4 点钟 -> 2 号扇区
  assert.equal(resolveSectorFromVector(70, 40, 6, 38), 2);
  // 6 点钟 -> 3 号扇区
  assert.equal(resolveSectorFromVector(0, 80, 6, 38), 3);
  // 8 点钟 -> 4 号扇区
  assert.equal(resolveSectorFromVector(-70, 40, 6, 38), 4);
  // 10 点钟 -> 5 号扇区
  assert.equal(resolveSectorFromVector(-70, -40, 6, 38), 5);

  // 非疾划悬停超出外径上限时返回 -1；疾划（Infinity）仍沿射线命中
  assert.equal(resolveSectorFromVector(0, -170, 6, 40, 180), 0);
  assert.equal(resolveSectorFromVector(0, -240, 6, 40, 180), -1);
  assert.equal(resolveSectorFromVector(0, -600, 6, 40, Infinity), 0);
});

test("radialMenuGeometry: polarToCartesian and SVG path builders produce valid commands", () => {
  const top = polarToCartesian(100, 100, 50, 0);
  assert.ok(Math.abs(top.x - 100) < 0.01 && Math.abs(top.y - 50) < 0.01);

  const sectorPath = buildAnnularSectorPath(100, 100, 40, 100, -28, 28);
  assert.match(sectorPath, /^M .+ A 100 100 0 0 1 .+ L .+ A 40 40 0 0 0 .+ Z$/);

  const arcPath = buildArcPath(100, 100, 100, -25, 25);
  assert.match(arcPath, /^M .+ A 100 100 0 0 1 .+$/);
});

test("splitWorkspace: applyMagneticSplit clamps range, handles NaN, and snaps to 35% / 50% / 65%", () => {
  assert.deepEqual(applyMagneticSplit(10), {
    percent: SPLIT_MIN_PERCENT,
    snappedAt: null,
  });
  assert.deepEqual(applyMagneticSplit(95), {
    percent: SPLIT_MAX_PERCENT,
    snappedAt: null,
  });
  assert.deepEqual(applyMagneticSplit(Number.NaN), {
    percent: 50,
    snappedAt: 50,
  });
  assert.deepEqual(applyMagneticSplit(36.2), { percent: 35, snappedAt: 35 });
  assert.deepEqual(applyMagneticSplit(48.5), { percent: 50, snappedAt: 50 });
  assert.deepEqual(applyMagneticSplit(63.4), { percent: 65, snappedAt: 65 });
  assert.deepEqual(applyMagneticSplit(42.34), { percent: 42.3, snappedAt: null });
});

test("splitWorkspace: golden presets and default right-pane resolution never collide with left pane", () => {
  assert.equal(SPLIT_GOLDEN_PRESETS.length, 6);
  for (const preset of SPLIT_GOLDEN_PRESETS) {
    assert.notEqual(preset.left, preset.right);
    assert.ok(preset.label && preset.desc);
  }
  assert.equal(resolveDefaultRightPage("business-initiation"), "downlinks");
  assert.equal(resolveDefaultRightPage("downlinks"), "messages");
  assert.equal(resolveDefaultRightPage("trade-transfer"), "bills");
  assert.equal(resolveDefaultRightPage("day-end"), "reconciliation");
  assert.equal(resolveDefaultRightPage("subjects", ["subjects", "bills"]), "bills");
  assert.notEqual(resolveDefaultRightPage("messages"), "messages");
});

test("demoStoryboards: theater mode entry is hidden by default while storyboard helpers stay valid", () => {
  assert.equal(ENABLE_DEMO_THEATER, false);
  assert.equal(DEMO_STORYBOARDS.length, 3);
  const ids = new Set();
  for (const board of DEMO_STORYBOARDS) {
    assert.ok(board.steps.length >= 5);
    for (const step of board.steps) {
      assert.ok(!ids.has(step.id), `Duplicate step id: ${step.id}`);
      ids.add(step.id);
      assert.ok(step.pageId && step.title && step.caption);
    }
  }
  assert.equal(resolveStoryboardById("non-existent").id, DEMO_STORYBOARDS[0].id);
  assert.equal(clampStepIndex(DEMO_STORYBOARDS[0], -5), 0);
  assert.equal(
    clampStepIndex(DEMO_STORYBOARDS[0], 999),
    DEMO_STORYBOARDS[0].steps.length - 1,
  );
});
