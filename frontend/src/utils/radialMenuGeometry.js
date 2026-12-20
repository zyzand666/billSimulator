/**
 * 金融仪表星环菜单（Radial Pie Menu）纯几何计算工具。
 * 角度坐标系约定：0° 位于 12 点钟（正上方），顺时针递增（90°=3点，180°=6点，270°=9点）。
 */

export function polarToCartesian(cx, cy, radius, angleDeg) {
  const rad = ((angleDeg - 90) * Math.PI) / 180;
  return {
    x: cx + radius * Math.cos(rad),
    y: cy + radius * Math.sin(rad),
  };
}

/**
 * 将菜单圆心钳制在可视视口安全区域内，避免靠近窗口边缘或双屏分界线时被裁切。
 */
export function clampMenuCenter(
  x,
  y,
  radius,
  viewportWidth,
  viewportHeight,
  margin = 16,
) {
  const safeR = Math.max(0, Number(radius) || 0);
  const safeM = Math.max(0, Number(margin) || 0);
  const vw = Math.max(0, Number(viewportWidth) || 0);
  const vh = Math.max(0, Number(viewportHeight) || 0);
  const minX = safeR + safeM;
  const maxX = vw - safeR - safeM;
  const minY = safeR + safeM;
  const maxY = vh - safeR - safeM;
  const clampedX =
    maxX < minX
      ? vw / 2
      : Math.min(Math.max(Number(x) || 0, minX), maxX);
  const clampedY =
    maxY < minY
      ? vh / 2
      : Math.min(Math.max(Number(y) || 0, minY), maxY);
  return {
    x: Math.round(clampedX),
    y: Math.round(clampedY),
  };
}

/**
 * 根据指针相对圆心的偏移向量计算命中的扇区索引（0 起步，0 号扇区正对 12 点钟方向）。
 * 在中心死区半径内或超过外圈上限（如非疾划悬停远离菜单）时返回 -1。
 */
export function resolveSectorFromVector(
  dx,
  dy,
  sectorCount,
  deadzoneRadius = 36,
  maxRadius = Infinity,
) {
  const count = Math.max(1, Math.floor(Number(sectorCount) || 0));
  const dist = Math.hypot(dx, dy);
  if (dist < deadzoneRadius || dist > maxRadius) {
    return -1;
  }
  const step = 360 / count;
  // atan2(dy, dx) 中 0° 在 3 点钟；+90° 旋转到 12 点钟为 0°；+step/2 让 0 号扇区以 12 点钟为中心
  let angle = (Math.atan2(dy, dx) * 180) / Math.PI + 90 + step / 2;
  angle = ((angle % 360) + 360) % 360;
  return Math.floor(angle / step) % count;
}

/**
 * 生成 SVG 环形扇区（圆角内/外弧）路径。
 */
export function buildAnnularSectorPath(
  cx,
  cy,
  innerR,
  outerR,
  startDeg,
  endDeg,
) {
  const sweep = endDeg - startDeg;
  const largeArc = sweep > 180 ? 1 : 0;
  const outerStart = polarToCartesian(cx, cy, outerR, startDeg);
  const outerEnd = polarToCartesian(cx, cy, outerR, endDeg);
  const innerEnd = polarToCartesian(cx, cy, innerR, endDeg);
  const innerStart = polarToCartesian(cx, cy, innerR, startDeg);
  return [
    `M ${outerStart.x.toFixed(2)} ${outerStart.y.toFixed(2)}`,
    `A ${outerR} ${outerR} 0 ${largeArc} 1 ${outerEnd.x.toFixed(2)} ${outerEnd.y.toFixed(2)}`,
    `L ${innerEnd.x.toFixed(2)} ${innerEnd.y.toFixed(2)}`,
    `A ${innerR} ${innerR} 0 ${largeArc} 0 ${innerStart.x.toFixed(2)} ${innerStart.y.toFixed(2)}`,
    "Z",
  ].join(" ");
}

/**
 * 生成外沿高亮弧线路径（用于选中扇区的发光指示边）。
 */
export function buildArcPath(cx, cy, radius, startDeg, endDeg) {
  const sweep = endDeg - startDeg;
  const largeArc = sweep > 180 ? 1 : 0;
  const start = polarToCartesian(cx, cy, radius, startDeg);
  const end = polarToCartesian(cx, cy, radius, endDeg);
  return `M ${start.x.toFixed(2)} ${start.y.toFixed(2)} A ${radius} ${radius} 0 ${largeArc} 1 ${end.x.toFixed(2)} ${end.y.toFixed(2)}`;
}
