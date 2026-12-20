/**
 * SVG 文本视觉宽度估算与截断工具（供血缘星图、流转图谱与因果泳道共用）。
 */

export function measureVisualUnits(text) {
  let units = 0;
  for (const ch of String(text ?? "")) {
    units += ch.charCodeAt(0) > 255 ? 1.0 : 0.58;
  }
  return units;
}

export function ellipsizeByUnits(text, maxUnits = 20) {
  const str = String(text ?? "");
  let acc = 0;
  let out = "";
  for (const ch of str) {
    const w = ch.charCodeAt(0) > 255 ? 1.0 : 0.58;
    if (acc + w > maxUnits) return `${out}…`;
    acc += w;
    out += ch;
  }
  return str;
}
