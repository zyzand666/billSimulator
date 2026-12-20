/**
 * 运行环境徽标的名称规范化和颜色分配。
 *
 * <p>职责契约：只做纯展示计算，不发起请求、不读写浏览器存储，也不参与业务校验。
 * 标准环境名称（DEV/ST/UAT/REPRD 等）保留固定颜色；其他项目自定义名称
 * （例如“中开财司DEV”“TMS3.0 ST”）按名称哈希稳定分配 HSL 颜色，
 * 保证同名同色、不同名通常不同色。</p>
 */

export const DEFAULT_ENVIRONMENT_NAME = "DEV";

/**
 * 标准环境的固定色相。色相只决定颜色，具体明度/饱和度由 CSS 变量统一控制，
 * 保证在深色侧边栏上都有足够对比度。
 */
const STANDARD_ENVIRONMENT_HUES = {
  DEV: 210,
  ST: 150,
  UAT: 38,
  REPRD: 355,
  PRD: 355,
  PROD: 355,
  SIT: 168,
};

/**
 * 去掉首尾空白；空值回退 DEV。
 *
 * @param {unknown} value 配置值。
 * @returns {string} 可直接显示的环境名称。
 */
export function normalizeEnvironmentName(value) {
  const label = typeof value === "string" ? value.trim() : "";
  return label || DEFAULT_ENVIRONMENT_NAME;
}

/**
 * 稳定的 32 位 FNV-1a 字符串哈希，避免同一环境在刷新后变色，
 * 同时让相近的项目名尽量落到不同色相。
 *
 * @param {string} value 环境名称。
 * @returns {number} 无符号 32 位哈希。
 */
function hashEnvironmentName(value) {
  let hash = 0x811c9dc5;
  for (let index = 0; index < value.length; index += 1) {
    hash ^= value.charCodeAt(index);
    hash = Math.imul(hash, 0x01000193) >>> 0;
  }
  return hash;
}

/**
 * 计算环境徽标色相。
 *
 * @param {string} label 已规范化的环境名称。
 * @returns {number} 0-359 的色相。
 */
function resolveEnvironmentHue(label) {
  const upper = label.toUpperCase();
  if (Object.prototype.hasOwnProperty.call(STANDARD_ENVIRONMENT_HUES, upper)) {
    return STANDARD_ENVIRONMENT_HUES[upper];
  }
  return hashEnvironmentName(upper) % 360;
}

/**
 * 返回徽标显示文本、色相和 CSS 变量。
 *
 * @param {unknown} name 配置的环境名称。
 * @returns {{label: string, hue: number, style: Record<string, string>}} 徽标属性。
 */
export function environmentBadge(name) {
  const label = normalizeEnvironmentName(name);
  const hue = resolveEnvironmentHue(label);
  return {
    label,
    hue,
    style: {
      "--env-badge-bg": `hsl(${hue}, 52%, 19%)`,
      "--env-badge-border": `hsl(${hue}, 45%, 46%)`,
      "--env-badge-color": `hsl(${hue}, 90%, 90%)`,
    },
  };
}
