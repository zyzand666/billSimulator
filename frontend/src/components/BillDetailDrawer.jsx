import { useEffect, useState } from "react";
import { BillSpecimenModal } from "./BillSpecimenModal";
import { SideDrawer } from "./SideDrawer";
import {
  BILL_CIRCULATION_LABELS,
  BILL_RISK_LABELS,
  BILL_STATUS_LABELS,
  BILL_TYPE_LABELS,
} from "../constants/labels";
import { formatAmount, formatTime } from "../utils/formatters";
import { formatBillRange, formatRangePair } from "../utils/subrange";

const TRANSFERABILITY_LABELS = {
  EM00: "可转让",
  EM01: "不得转让",
};

const MEDIA_LABELS = {
  ME02: "电子票据",
};

function billStatusTone(status) {
  if (status === "已收票") return "active";
  if (status === "已结清" || status === "已结束") return "settled";
  if (status === "已到期" || status === "已拒付" || status === "已终止") {
    return "warning";
  }
  if (status === "已出票" || status === "已承兑") return "pending";
  return "neutral";
}

function valueOrDash(value) {
  if (value === null || value === undefined || value === "") return "-";
  return value;
}

function Field({ label, children, mono = false, wide = false }) {
  return (
    <div
      className={[wide ? "wide" : "", mono ? "mono" : ""]
        .filter(Boolean)
        .join(" ")}
    >
      <dt>{label}</dt>
      <dd>{children ?? "-"}</dd>
    </div>
  );
}

function PartyCard({ role, name, identifier, code, channelCode }) {
  return (
    <section className="bill-detail-party">
      <header>
        <strong>{role}</strong>
        <span>{name || identifier || code || "名称未匹配"}</span>
      </header>
      <dl className="bill-detail-party-grid">
        <Field label="主体识别代码" mono>
          {valueOrDash(identifier ?? code)}
        </Field>
        <Field label="参与者代码" mono>
          {valueOrDash(code)}
        </Field>
        <Field label="业务渠道" mono>
          {valueOrDash(channelCode)}
        </Field>
      </dl>
    </section>
  );
}

/**
 * 日终明细的票据详情抽屉。
 *
 * <p>按 `billId` 读取 `GET /api/bills/{id}`，展示票据要素、出票日、到期日、金额和
 * 出票人/承兑人/收款人/当前持票人信息；只读，不修改票据状态。
 * 打开和关闭的层叠行为由 `SideDrawer` 统一处理。
 */
export function BillDetailDrawer({
  open,
  billId,
  nested = false,
  nestedOverlay = false,
  hint = "点击左侧其他日终明细可直接切换；按 Esc 关闭。",
  onOpenBill = null,
  onClose,
}) {
  const [bill, setBill] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [specimenOpen, setSpecimenOpen] = useState(false);

  useEffect(() => {
    if (!open || !billId) {
      setSpecimenOpen(false);
      return undefined;
    }
    let cancelled = false;
    setBill(null);
    setError("");
    setLoading(true);
    fetch(`/api/bills/${billId}`)
      .then(async (response) => {
        if (!response.ok) {
          throw new Error(
            response.status === 404
              ? "票据不存在或已被删除"
              : `票据详情加载失败（HTTP ${response.status}）`,
          );
        }
        return response.json();
      })
      .then((body) => {
        if (!cancelled) setBill(body);
      })
      .catch((exception) => {
        if (!cancelled) setError(exception.message || "票据详情加载失败");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [open, billId]);

  const flags = [];
  if (bill?.frozenFlag) flags.push("冻结");
  if (bill?.stopPaymentFlag) flags.push("止付");
  if (bill?.overdueFlag) flags.push("逾期");
  if (bill?.settledFlag) flags.push("已结清");
  if (bill?.riskStatus && bill.riskStatus !== "RS00") {
    flags.push(BILL_RISK_LABELS[bill.riskStatus] ?? bill.riskStatus);
  }

  const parentRange =
    bill?.parentRangeStartNo !== null && bill?.parentRangeStartNo !== undefined
      ? { start: bill.parentRangeStartNo, end: bill.parentRangeEndNo }
      : null;

  return (
    <SideDrawer
      open={open}
      title="票据明细"
      subtitle={
        bill
          ? `${bill.packageNo} · 子票区间 ${formatBillRange(bill)}`
          : loading
            ? "正在加载票据详情"
            : "票据详情"
      }
      hint={hint}
      nested={nested}
      nestedOverlay={nestedOverlay}
      resetKey={billId}
      onClose={onClose}
    >
      {loading && <p className="empty">正在加载票据详情</p>}
      {!loading && error && (
        <p className="empty bill-detail-error" role="alert">
          {error}
        </p>
      )}
      {!loading && !error && !bill && (
        <p className="empty">未选择票据</p>
      )}
      {!loading && !error && bill && (
        <div className="bill-detail">
          <div className="bill-detail-quick-bar">
            <button
              type="button"
              className="bill-specimen-trigger"
              onClick={() => setSpecimenOpen(true)}
            >
              票面正背面
            </button>
            {onOpenBill ? (
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  onClose();
                  onOpenBill({
                    packageNo: bill.packageNo,
                    subrangeStart: bill.rangeStartNo,
                    subrangeEnd: bill.rangeEndNo,
                  });
                }}
              >
                在票据查询中打开（看交易链路与报文）→
              </button>
            ) : (
              <a
                className="ghost button-link"
                href={
                  bill.rangeStartNo !== null && bill.rangeStartNo !== undefined
                    ? `#bills?packageNo=${encodeURIComponent(bill.packageNo)}&subrangeStart=${bill.rangeStartNo}&subrangeEnd=${bill.rangeEndNo}`
                    : `#bills?packageNo=${encodeURIComponent(bill.packageNo)}`
                }
                onClick={onClose}
              >
                在票据查询中打开（看交易链路与报文）→
              </a>
            )}
            <a
              className="ghost button-link"
              href={
                bill.rangeStartNo !== null && bill.rangeStartNo !== undefined
                  ? `#messages?packageNo=${encodeURIComponent(bill.packageNo)}&subrangeStart=${bill.rangeStartNo}&subrangeEnd=${bill.rangeEndNo}`
                  : `#messages?packageNo=${encodeURIComponent(bill.packageNo)}`
              }
              onClick={onClose}
            >
              全部相关报文
            </a>
          </div>
          <div className="bill-detail-hero">
            <div>
              <span>票面金额</span>
              <strong>CNY {formatAmount(bill.faceAmount)}</strong>
            </div>
            <div>
              <span>出票日</span>
              <strong>{valueOrDash(bill.issueDate)}</strong>
            </div>
            <div>
              <span>到期日</span>
              <strong>{valueOrDash(bill.dueDate)}</strong>
            </div>
            <div>
              <span>票据状态</span>
              <strong
                className={`pill bill-status-${billStatusTone(bill.billStatus)}`}
              >
                {BILL_STATUS_LABELS[bill.billStatus] ?? valueOrDash(bill.billStatus)}
              </strong>
            </div>
          </div>

          {flags.length > 0 && (
            <div className="bill-detail-flags">
              {flags.map((flag) => (
                <span key={flag} className="bill-flag">
                  {flag}
                </span>
              ))}
            </div>
          )}

          <h3>票据要素</h3>
          <dl className="bill-detail-grid">
            <Field label="票据包号" mono wide>
              {valueOrDash(bill.packageNo)}
            </Field>
            <Field label="子票区间" mono>
              {formatBillRange(bill)}
            </Field>
            <Field label="票据种类">
              {(BILL_TYPE_LABELS[bill.billType] ?? valueOrDash(bill.billType)) +
                (bill.billType ? `（${bill.billType}）` : "")}
            </Field>
            <Field label="票据介质">
              {(MEDIA_LABELS[bill.mediaCode] ?? valueOrDash(bill.mediaCode)) +
                (bill.mediaCode ? `（${bill.mediaCode}）` : "")}
            </Field>
            <Field label="票据来源" mono>
              {valueOrDash(bill.billSource)}
            </Field>
            <Field label="出票日">{valueOrDash(bill.issueDate)}</Field>
            <Field label="到期日">{valueOrDash(bill.dueDate)}</Field>
            <Field label="票面金额">CNY {formatAmount(bill.faceAmount)}</Field>
            <Field label="标准金额">CNY {formatAmount(bill.standardAmount)}</Field>
            <Field label="票据状态">
              {BILL_STATUS_LABELS[bill.billStatus] ?? valueOrDash(bill.billStatus)}
            </Field>
            <Field label="流通状态">
              {BILL_CIRCULATION_LABELS[bill.circulationFlag] ??
                valueOrDash(bill.circulationFlag)}
            </Field>
            <Field label="可否转让">
              {TRANSFERABILITY_LABELS[bill.transferabilityMark] ??
                valueOrDash(bill.transferabilityMark)}
            </Field>
            <Field label="风险状态">
              {BILL_RISK_LABELS[bill.riskStatus] ?? valueOrDash(bill.riskStatus)}
            </Field>
            <Field label="分包标志">
              {bill.splitFlag === null || bill.splitFlag === undefined
                ? "-"
                : bill.splitFlag
                  ? "可分包"
                  : "不可分包"}
            </Field>
            <Field label="原始包号" mono>
              {valueOrDash(bill.originalPackageNo)}
            </Field>
            {parentRange && (
              <Field label="父票据区间" mono>
                {formatRangePair(parentRange)}
              </Field>
            )}
            <Field label="版本号">{valueOrDash(bill.versionNo)}</Field>
            <Field label="入库时间">{formatTime(bill.createdAt)}</Field>
            <Field label="最后更新">{formatTime(bill.updatedAt)}</Field>
          </dl>

          <h3>参与方信息</h3>
          <div className="bill-detail-parties">
            <PartyCard
              role="出票人"
              name={bill.drawerName}
              identifier={bill.drawerParticipantIdentifier}
              code={bill.drawerParticipantCode}
              channelCode={bill.drawerChannelCode}
            />
            <PartyCard
              role="承兑人"
              name={bill.acceptorName}
              identifier={bill.acceptorParticipantIdentifier}
              code={bill.acceptorParticipantCode}
              channelCode={bill.acceptorChannelCode}
            />
            <PartyCard
              role="收款人"
              name={bill.payeeName}
              identifier={bill.payeeParticipantIdentifier}
              code={bill.payeeParticipantCode}
              channelCode={bill.payeeChannelCode}
            />
            <PartyCard
              role="当前持票人"
              name={bill.currentHolderName}
              identifier={bill.currentHolderParticipantIdentifier}
              code={bill.currentHolderParticipantCode}
              channelCode={bill.currentHolderChannelCode}
            />
          </div>

          <h3>状态与限制</h3>
          <dl className="bill-detail-grid">
            <Field label="冻结标志">{bill.frozenFlag ? "已冻结" : "未冻结"}</Field>
            <Field label="止付标志">
              {bill.stopPaymentFlag ? "已止付" : "未止付"}
            </Field>
            <Field label="逾期标志">
              {bill.overdueFlag ? "已逾期" : "未逾期"}
            </Field>
            <Field label="逾期日期">{valueOrDash(bill.overdueDate)}</Field>
            <Field label="结清标志">
              {bill.settledFlag ? "已结清" : "未结清"}
            </Field>
          </dl>
        </div>
      )}
      <BillSpecimenModal
        open={specimenOpen && open && Boolean(bill)}
        billId={bill?.id ?? null}
        onClose={() => setSpecimenOpen(false)}
      />
    </SideDrawer>
  );
}
