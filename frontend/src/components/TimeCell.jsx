import { formatDateParts } from "../utils/formatters";

/**
 * 列表时间列的统一两行式单元格。
 *
 * <p>第一行显示日期，第二行显示 24 小时制时间，用于压缩时间列宽度并保持各查询页一致；
 * 所有列表页的时间列必须复用本组件，不要各自拼接字符串。无时间时只显示 `-`。
 */
export function TimeCell({ value }) {
  const { date, time } = formatDateParts(value);
  return (
    <td className="time-cell">
      <span className="time-cell-date">{date}</span>
      {time && <small className="time-cell-time">{time}</small>}
    </td>
  );
}
