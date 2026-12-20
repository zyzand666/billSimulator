/**
 * 列表页右侧详情栏收起时的引导提示。
 *
 * <p>详情栏在未选中记录时会收起，列表占满整行；为了让用户知道“点行能看详情”，
 * 在表格上方显示一条虚线提示。宽度 ≤1180px 时右侧详情栏改为堆叠到列表下方，
 * 提示文案由“右侧”切换为“下方”，箭头同时改为向下。
 *
 * @param {{label: string}} props `label` 为详情内容名称，例如“报文详情与对话链”。
 */
export function DetailHint({ label = "详情" }) {
  return (
    <p className="detail-hint" role="note">
      <span className="detail-hint-dot" aria-hidden="true" />
      <span>
        点击表格任意一行，
        <span className="detail-hint-side">右侧</span>
        <span className="detail-hint-below">下方</span>
        会展开{label}
      </span>
      <span className="detail-hint-arrow" aria-hidden="true">
        →
      </span>
    </p>
  );
}
