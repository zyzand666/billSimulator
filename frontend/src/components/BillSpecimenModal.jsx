import { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import "../styles/billSpecimen.css";
import { FilterCombobox } from "./FilterCombobox";
import {
  BILL_CIRCULATION_LABELS,
  BILL_RISK_LABELS,
  BILL_STATUS_LABELS,
} from "../constants/labels";
import { formatAmount } from "../utils/formatters";
import { formatBillRange, formatRangePair } from "../utils/subrange";

const RMB_UNITS = [
  "十亿",
  "亿",
  "千万",
  "百万",
  "十万",
  "万",
  "千",
  "百",
  "十",
  "元",
  "角",
  "分",
];

const CN_NUMS = ["零", "壹", "贰", "叁", "肆", "伍", "陆", "柒", "捌", "玖"];
const CN_INT_RADICE = ["", "拾", "佰", "仟"];
const CN_INT_UNITS = ["", "万", "亿", "兆"];

const ENDOR_TYPE_LABELS = {
  ET01: "提示承兑",
  ET02: "保证",
  ET03: "质押",
  ET04: "质押解除",
  ET05: "转让背书",
  ET06: "冻结",
  ET07: "解除冻结",
  ET08: "增信",
  ET09: "提示付款",
  ET10: "追索",
  ET14: "贴现",
  ET15: "回购式贴现赎回",
  ET18: "出票登记",
};

const BILL_SOURCE_LABELS = {
  CS01: "CS01（金融机构票据业务系统）",
  CS02: "CS02（供应链票据平台）",
  CS03: "CS03（纸票登记）",
};

const RECOURSE_SCOPE_LABELS = {
  RS00: "全额追索",
  RS01: "部分追索",
  AR00: "可向全体前手追索",
  AR01: "仅向贴现后前手追索",
};

const SIGN_UP_LABELS = {
  SU00: "同意 / 生效",
  SU01: "拒绝 / 失败",
};

const SETTLEMENT_RESULT_LABELS = {
  R20: "清算成功（R20）",
  R21: "清算失败（R21）",
};

/**
 * 将 30 位票据（包）号按票交所规范分段：1-12-8-8-1。
 */
function formatOfficialPackageNo(raw) {
  const clean = String(raw ?? "").replace(/\s+/g, "");
  if (clean.length === 30) {
    return `${clean.slice(0, 1)} ${clean.slice(1, 13)} ${clean.slice(13, 21)} ${clean.slice(21, 29)} ${clean.slice(29)}`;
  }
  return clean || "-";
}

/**
 * 将金额转换为规范人民币大写（人民币……元整 / 角 / 分）。
 */
function amountToChineseUpper(amount) {
  const num = Number(amount);
  if (!Number.isFinite(num) || num < 0) return "-";
  const totalFen = Math.round(num * 100);
  if (totalFen === 0) return "人民币零元整";

  const integerPart = Math.floor(totalFen / 100);
  const jiao = Math.floor((totalFen % 100) / 10);
  const fen = totalFen % 10;

  let intStr = "";
  if (integerPart > 0) {
    const digits = String(integerPart);
    const len = digits.length;
    let zeroCount = 0;
    for (let i = 0; i < len; i += 1) {
      const d = Number(digits[i]);
      const p = len - i - 1;
      const q = Math.floor(p / 4);
      const m = p % 4;
      if (d === 0) {
        zeroCount += 1;
      } else {
        if (zeroCount > 0) intStr += CN_NUMS[0];
        zeroCount = 0;
        intStr += CN_NUMS[d] + CN_INT_RADICE[m];
      }
      if (m === 0 && zeroCount < 4) {
        intStr += CN_INT_UNITS[q];
      }
    }
    intStr += "元";
  }

  let decStr = "";
  if (jiao === 0 && fen === 0) {
    decStr = "整";
  } else {
    if (jiao > 0) {
      decStr += `${CN_NUMS[jiao]}角`;
    } else if (integerPart > 0 && fen > 0) {
      decStr += "零";
    }
    if (fen > 0) {
      decStr += `${CN_NUMS[fen]}分`;
    }
  }
  return `人民币${intStr}${decStr}`;
}

/**
 * 拆解金额为 12 位人民币方格数组（十亿至分，首位前补 ￥）。
 */
function buildRmbDigits(amount) {
  const num = Number(amount);
  const cells = Array(12).fill("");
  if (!Number.isFinite(num) || num < 0) return cells;
  const str = String(Math.round(num * 100));
  if (str.length > 12) {
    // 超过 12 位（≥ 100 亿元）时避免静默截掉高位，首位标 + 提示超限。
    cells[0] = "+";
    const tail = str.slice(-11);
    for (let i = 0; i < tail.length; i += 1) {
      cells[i + 1] = tail[i];
    }
    return cells;
  }
  const start = 12 - str.length;
  if (start > 0) cells[start - 1] = "￥";
  for (let i = 0; i < str.length; i += 1) {
    const idx = start + i;
    if (idx >= 0 && idx < 12) cells[idx] = str[i];
  }
  return cells;
}

/**
 * 按票交所票面规范推导底色主题、标准抬头和票种说明。
 */
function classifyBillAppearance(bill, acceptor) {
  const pkg = String(bill?.packageNo ?? "").trim();
  const prefix = pkg.charAt(0);
  const isCommercial =
    prefix === "6" ||
    prefix === "7" ||
    (!["5", "8"].includes(prefix) && bill?.billType === "AC02");
  const isSupplyChain =
    prefix === "7" || prefix === "8" || bill?.billSource === "CS02";

  const acceptorName = String(
    acceptor?.name ?? bill?.acceptorName ?? "",
  ).trim();
  const acceptorCode = String(
    acceptor?.openBankCode ??
      acceptor?.participantCode ??
      bill?.acceptorParticipantCode ??
      "",
  ).trim();
  const branchClass = String(acceptor?.branchClass ?? "").toUpperCase();
  const isFinanceCompany =
    !isCommercial &&
    (acceptorName.includes("财务") ||
      branchClass.includes("FINANCE") ||
      branchClass === "BC03" ||
      acceptorCode.startsWith("9"));

  let title = "电子银行承兑汇票";
  if (isCommercial) {
    title = "电子商业承兑汇票";
  } else if (isFinanceCompany) {
    title = "电子财务公司承兑汇票";
  }

  const theme = isCommercial ? "theme-corp" : "theme-bank";
  const paletteLabel = isCommercial
    ? isSupplyChain
      ? "供应链商票 · 同商票底色（浅粉紫 ↔ 浅暖鹅黄 ↔ 浅粉紫）"
      : "商票标准底色（浅粉紫 ↔ 浅暖鹅黄 ↔ 浅粉紫）"
    : isSupplyChain
      ? "供应链银票/财票 · 同银票底色（浅冰蓝 ↔ 暖杏米白 ↔ 浅冰蓝）"
      : isFinanceCompany
        ? "财票 · 同银票底色（浅冰蓝 ↔ 暖杏米白 ↔ 浅冰蓝）"
        : "银票标准底色（浅冰蓝 ↔ 暖杏米白 ↔ 浅冰蓝）";

  const subParts = [];
  if (isSupplyChain) {
    subParts.push(
      isCommercial ? "供应链票据平台签发 · 供应链商票" : "供应链票据平台签发 · 供应链银票",
    );
  } else {
    subParts.push(
      isCommercial
        ? "金融机构签发 · 商票"
        : isFinanceCompany
          ? "财务公司承兑 · 财票"
          : "金融机构签发 · 银票",
    );
  }
  if (["5", "6", "7", "8"].includes(prefix)) {
    subParts.push(`首位 ${prefix}`);
  }
  if (bill?.splitFlag !== null && bill?.splitFlag !== undefined) {
    subParts.push(Number(bill.splitFlag) === 0 ? "不可拆分" : "可拆分");
  }

  return {
    theme,
    title,
    paletteLabel,
    subTag: subParts.join(" · "),
    isCommercial,
    isSupplyChain,
    isFinanceCompany,
  };
}

function resolveDisplayStatus(bill, role) {
  if (role === "TRANSFERRED") return "票据已转出";
  if (role === "GUARANTOR") return "票据已保证";
  if (role === "RELEASED_PLEDGEE") return "票据质押已解除";
  const raw = bill?.billStatus;
  const label = BILL_STATUS_LABELS[raw] ?? raw ?? "-";
  const circ = bill?.circulationFlag
    ? BILL_CIRCULATION_LABELS[bill.circulationFlag] ?? bill.circulationFlag
    : "";
  return circ && circ !== label ? `${label}（${circ}）` : label;
}

function formatRiskSummary(bill) {
  const items = [];
  if (bill?.frozenFlag) items.push("已冻结");
  if (bill?.stopPaymentFlag) items.push("已止付");
  if (bill?.overdueFlag) {
    items.push(bill.overdueDate ? `已逾期（${bill.overdueDate}）` : "已逾期");
  }
  if (bill?.riskStatus && bill.riskStatus !== "RS00") {
    items.push(BILL_RISK_LABELS[bill.riskStatus] ?? bill.riskStatus);
  }
  return items.length ? items.join(" · ") : "无冻结 · 无止付 · 未逾期";
}

function formatTradeInfoText(tradeInfo) {
  if (!tradeInfo || !tradeInfo.activeCount) {
    return "未登记 CIM.031 贸易背景信息";
  }
  const parts = [`有效登记 ${tradeInfo.activeCount} 条`];
  if (tradeInfo.issueCount) parts.push(`出票 ${tradeInfo.issueCount}`);
  if (tradeInfo.endorsementCount) parts.push(`背书 ${tradeInfo.endorsementCount}`);
  return `${parts.join(" · ")}（CIM.031）`;
}

function formatSplitSourceText(bill) {
  if (bill?.splitFlag !== null && bill?.splitFlag !== undefined && Number(bill.splitFlag) === 0) {
    return "子票区间 = 0（签发时约定不可拆分）";
  }
  if (
    bill?.parentRangeStartNo !== null &&
    bill?.parentRangeStartNo !== undefined &&
    bill?.parentRangeEndNo !== null &&
    bill?.parentRangeEndNo !== undefined
  ) {
    const parent = formatRangePair({
      start: bill.parentRangeStartNo,
      end: bill.parentRangeEndNo,
    });
    return `原父区间 ${parent} 拆出本子包 ${formatBillRange(bill)}`;
  }
  return "整包初始区间（未拆包）";
}

function partyAccountLine(party) {
  if (!party) return "-";
  return party.accountNo || party.ticketAccountNo || party.participantCode || "-";
}

function partyBankLine(party) {
  if (!party) return "-";
  const name = party.openBankName || "";
  const code = party.openBankCode || party.participantCode || "";
  if (name && code) return `${name}（${code}）`;
  return name || code || "-";
}

/**
 * CPES 新一代电子商业汇票正背面标准票样弹窗。
 *
 * <p>只读读取 `GET /api/bills/{id}/specimen`，按上海票据交易所《票据包信息展示格式标准说明》
 * 还原银票/财票/供应链银票（浅冰蓝↔暖杏米白）与商票/供应链商票（浅粉紫↔浅暖鹅黄）对称底色、
 * 防伪暗纹、30 位票号分段、未承兑规则、角色视角状态覆写和背面流转链。
 */
export function BillSpecimenModal({ open, billId, onClose }) {
  const [data, setData] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [viewMode, setViewMode] = useState("both");
  const [role, setRole] = useState("HOLDER");
  const [showSpecs, setShowSpecs] = useState(false);

  useEffect(() => {
    if (!open || !billId) return undefined;
    let cancelled = false;
    setData(null);
    setError("");
    setLoading(true);
    setViewMode("both");
    setRole("HOLDER");
    fetch(`/api/bills/${billId}/specimen`)
      .then(async (response) => {
        if (!response.ok) {
          throw new Error(
            response.status === 404
              ? "票据不存在或已被删除"
              : `票面数据加载失败（HTTP ${response.status}）`,
          );
        }
        return response.json();
      })
      .then((body) => {
        if (!cancelled) setData(body);
      })
      .catch((exception) => {
        if (!cancelled) setError(exception.message || "票面数据加载失败");
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [open, billId]);

  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  useEffect(() => {
    if (!open) return undefined;
    const handleKeyDown = (event) => {
      if (event.key !== "Escape") return;
      event.preventDefault();
      event.stopPropagation();
      onCloseRef.current?.();
    };
    // 捕获阶段优先拦截 Esc，避免同时关闭底层的票据详情抽屉。
    document.addEventListener("keydown", handleKeyDown, { capture: true });
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    return () => {
      document.removeEventListener("keydown", handleKeyDown, { capture: true });
      document.body.style.overflow = previousOverflow;
    };
  }, [open]);

  if (!open) return null;

  const bill = data?.bill ?? null;
  const accepted = data?.accepted !== false;
  const drawer = data?.drawer ?? null;
  const payee = data?.payee ?? null;
  const acceptor = data?.acceptor ?? null;
  const discountBank = data?.discountBank ?? null;
  const guarantees = Array.isArray(data?.guarantees) ? data.guarantees : [];
  const history = Array.isArray(data?.history) ? data.history : [];
  const tradeInfo = data?.tradeInfo ?? null;
  const backEndorsement = data?.backEndorsement ?? null;
  const appearance = bill ? classifyBillAppearance(bill, acceptor) : null;
  const displayStatus = bill ? resolveDisplayStatus(bill, role) : "-";
  const digits = bill ? buildRmbDigits(bill.faceAmount) : Array(12).fill("");
  const splittable =
    bill?.splitFlag === null ||
    bill?.splitFlag === undefined ||
    Number(bill.splitFlag) !== 0;
  const transferable = bill?.transferabilityMark !== "EM01";
  const officialPackageNo = bill ? formatOfficialPackageNo(bill.packageNo) : "-";
  const subrangeText = bill ? formatBillRange(bill) : "-";

  return createPortal(
    <div
      className="dialog-layer bill-specimen-layer"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget) onClose();
      }}
    >
      <div
        className={`dialog-card bill-specimen-dialog ${showSpecs ? "" : "hide-specs"}`.trim()}
        role="dialog"
        aria-modal="true"
        aria-labelledby="bill-specimen-dialog-title"
      >
        <div className="bill-specimen-toolbar">
          <div className="bill-specimen-toolbar-title">
            <h2 id="bill-specimen-dialog-title">
              CPES 票据正背面展示
              {bill && (
                <span className="bill-specimen-toolbar-code mono">
                  {bill.packageNo}
                </span>
              )}
            </h2>
            <p>
              依据上海票据交易所展示规范还原官方底色、防伪暗纹、未承兑规则与背面流转轨迹
            </p>
          </div>

          <div className="bill-specimen-toolbar-controls">
            <div className="bill-specimen-seg" role="tablist" aria-label="票面视图">
              {[
                ["front", "票据正面"],
                ["back", "票据背面"],
                ["both", "正背面同屏"],
              ].map(([key, label]) => (
                <button
                  key={key}
                  type="button"
                  role="tab"
                  aria-selected={viewMode === key}
                  className={viewMode === key ? "active" : ""}
                  onClick={() => setViewMode(key)}
                >
                  {label}
                </button>
              ))}
            </div>

            <div className="bill-specimen-role">
              <span>查看视角</span>
              <FilterCombobox
                id="bill-specimen-role-select"
                ariaLabel="查看视角"
                compact
                includeEmpty={false}
                fieldClassName="bill-specimen-role-combobox"
                value={role}
                onChange={setRole}
                options={[
                  {
                    value: "HOLDER",
                    primary: "当前持票人",
                    secondary: "最新状态",
                  },
                  {
                    value: "TRANSFERRED",
                    primary: "已转出前手",
                    secondary: "票据已转出",
                  },
                  {
                    value: "GUARANTOR",
                    primary: "保证人",
                    secondary: "票据已保证",
                  },
                  {
                    value: "RELEASED_PLEDGEE",
                    primary: "原质权人",
                    secondary: "票据质押已解除",
                  },
                ]}
              />
            </div>

            <button
              type="button"
              className={`ghost bill-specimen-spec-btn ${showSpecs ? "is-active" : ""}`.trim()}
              onClick={() => setShowSpecs((prev) => !prev)}
            >
              {showSpecs ? "✓ 规范节点标注" : "规范节点标注"}
            </button>

            <button
              type="button"
              className="ghost"
              onClick={() => window.print()}
              disabled={!bill}
            >
              打印票样
            </button>

            <button
              type="button"
              className="ghost bill-specimen-close"
              onClick={onClose}
              aria-label="关闭票面正背面"
            >
              关闭
            </button>
          </div>
        </div>

        <div className="bill-specimen-legend">
          <span className="bill-specimen-legend-item">
            <span className="bill-specimen-swatch swatch-bank" />
            <span>金融机构类（银票 5 / 财票 5 / 供应链银票 8）：浅冰蓝 ↔ 暖杏米白</span>
          </span>
          <span className="bill-specimen-legend-item">
            <span className="bill-specimen-swatch swatch-corp" />
            <span>商业信用类（商票 6 / 供应链商票 7）：浅粉紫 ↔ 浅暖鹅黄</span>
          </span>
          <span className="bill-specimen-legend-note">
            供应链票据不设第三套底色，依承兑人属性随银票/商票
          </span>
        </div>

        <div className="bill-specimen-stage">
          {loading && <p className="empty">正在加载票据正背面数据…</p>}
          {!loading && error && (
            <p className="empty bill-detail-error" role="alert">
              {error}
            </p>
          )}
          {!loading && !error && bill && appearance && (
            <>
              {(viewMode === "front" || viewMode === "both") && (
                <section className={`bill-specimen-sheet ${appearance.theme}`}>
                  <div className="bill-specimen-guilloche" aria-hidden="true" />
                  <div className="bill-specimen-watermark" aria-hidden="true">
                    上海票据交易所 · 新一代仿真票样
                  </div>

                  <div className="bill-specimen-head">
                    <div className="bill-specimen-head-left">
                      <div className="bill-specimen-emblem">
                        <span className="bill-specimen-emblem-mark">票</span>
                        <span>中国票据业务系统</span>
                        <span className="bill-specimen-tag">系统 Logo</span>
                      </div>
                      <div>
                        显示日期：
                        <strong className="mono">
                          {data.displayDate ?? "-"}
                        </strong>
                        <span className="bill-specimen-tag">业务日期</span>
                      </div>
                    </div>

                    <div className="bill-specimen-head-center">
                      <h3>{appearance.title}</h3>
                      <div className="bill-specimen-head-subtitle">
                        票据正面 · {appearance.paletteLabel}
                        <span className="bill-specimen-tag">宋体加粗居中</span>
                      </div>
                    </div>

                    <div className="bill-specimen-head-right">
                      <div>
                        票据状态：
                        <strong className="bill-specimen-status">
                          {displayStatus}
                        </strong>
                        <span className="bill-specimen-tag">
                          {role === "HOLDER" ? "最新状态" : "角色覆写"}
                        </span>
                      </div>
                      <div className="bill-specimen-subtag">
                        {appearance.subTag}
                      </div>
                    </div>
                  </div>

                  <div className="bill-specimen-strip">
                    <div>
                      出票日期：
                      <strong className="mono">{bill.issueDate ?? "-"}</strong>
                      <span className="bill-specimen-sep">|</span>
                      汇票到期日：
                      <strong className="mono">{bill.dueDate ?? "-"}</strong>
                      <span className="bill-specimen-tag">
                        &lt;IssDt&gt;/&lt;DueDt&gt;
                      </span>
                    </div>
                    <div className="bill-specimen-strip-right">
                      <span>
                        票据（包）号：
                        <strong className="mono bill-specimen-pkgno">
                          {officialPackageNo}
                        </strong>
                        <span className="bill-specimen-tag">
                          &lt;CdNo&gt; 1-12-8-8-1
                        </span>
                      </span>
                      <span>
                        子票区间：
                        {splittable ? (
                          <strong className="mono">{subrangeText}</strong>
                        ) : (
                          <>
                            <strong className="mono bill-specimen-danger">0</strong>
                            <span className="bill-specimen-stamp">不可拆分</span>
                          </>
                        )}
                        <span className="bill-specimen-tag">&lt;CdRange&gt;</span>
                      </span>
                    </div>
                  </div>

                  <table className="bill-specimen-grid">
                    <colgroup>
                      <col style={{ width: "32px" }} />
                      <col style={{ width: "124px" }} />
                      <col style={{ width: "calc(50% - 156px)" }} />
                      <col style={{ width: "32px" }} />
                      <col style={{ width: "124px" }} />
                      <col style={{ width: "calc(50% - 156px)" }} />
                    </colgroup>
                    <tbody>
                      <tr>
                        <th rowSpan={3} className="group-head">
                          出票人
                        </th>
                        <th>全称</th>
                        <td>
                          <strong>
                            {drawer?.name ?? bill.drawerName ?? "-"}
                          </strong>
                          <span className="bill-specimen-tag">&lt;DwrInf&gt;</span>
                        </td>
                        <th rowSpan={3} className="group-head">
                          收款人
                        </th>
                        <th>全称</th>
                        <td>
                          <strong>
                            {payee?.name ?? bill.payeeName ?? "-"}
                          </strong>
                          <span className="bill-specimen-tag">&lt;PyeeInf&gt;</span>
                        </td>
                      </tr>
                      <tr>
                        <th>账号 / 信用代码</th>
                        <td className="mono bill-specimen-cell-small">
                          {partyAccountLine(drawer)}
                          {drawer?.creditCode && (
                            <div className="bill-specimen-muted">
                              {drawer.creditCode}
                            </div>
                          )}
                        </td>
                        <th>账号 / 信用代码</th>
                        <td className="mono bill-specimen-cell-small">
                          {partyAccountLine(payee)}
                          {payee?.creditCode && (
                            <div className="bill-specimen-muted">
                              {payee.creditCode}
                            </div>
                          )}
                        </td>
                      </tr>
                      <tr>
                        <th>开户银行</th>
                        <td>{partyBankLine(drawer)}</td>
                        <th>开户银行</th>
                        <td>{partyBankLine(payee)}</td>
                      </tr>

                      <tr>
                        <th colSpan={2}>票据（包）金额</th>
                        <td colSpan={2}>
                          <div className="bill-specimen-amount-cn">
                            <strong>
                              {amountToChineseUpper(bill.faceAmount)}
                            </strong>
                            <span className="bill-specimen-muted">
                              标准金额 CNY {formatAmount(bill.standardAmount)}
                              <span className="bill-specimen-tag">
                                &lt;CdAmt&gt;
                              </span>
                            </span>
                          </div>
                        </td>
                        <td colSpan={2} className="bill-specimen-digits-td">
                          <div className="bill-specimen-digits">
                            {RMB_UNITS.map((unit, idx) => (
                              <div
                                key={unit}
                                className={`bill-specimen-digit ${idx >= 10 ? "is-dec" : ""}`.trim()}
                              >
                                <span className="bill-specimen-digit-unit">
                                  {unit}
                                </span>
                                <span className="bill-specimen-digit-val">
                                  {digits[idx] || "\u00A0"}
                                </span>
                              </div>
                            ))}
                          </div>
                        </td>
                      </tr>

                      <tr>
                        <th rowSpan={2} className="group-head">
                          承兑人信息
                        </th>
                        <th>全称 / 账号</th>
                        <td>
                          {accepted ? (
                            <>
                              <strong>
                                {acceptor?.name ?? bill.acceptorName ?? "-"}
                              </strong>
                              <div className="mono bill-specimen-muted">
                                {partyAccountLine(acceptor)}
                              </div>
                              <span className="bill-specimen-tag">
                                &lt;AcptPsnInf&gt;
                              </span>
                            </>
                          ) : (
                            <>
                              <span className="bill-specimen-muted italic">
                                （未完成承兑，规范要求此处不得展示承兑人信息）
                              </span>
                              <span className="bill-specimen-tag">强制隐藏</span>
                            </>
                          )}
                        </td>
                        <th rowSpan={2} className="group-head">
                          承兑信息
                        </th>
                        <th>承兑承诺</th>
                        <td>
                          {accepted ? (
                            <>
                              <strong>本汇票已经承兑，到期无条件付款</strong>
                              <div className="bill-specimen-muted">
                                承兑日期：{data.acceptDate ?? bill.issueDate ?? "-"}
                              </div>
                            </>
                          ) : (
                            <>
                              <strong className="bill-specimen-danger">
                                本汇票尚未完成承兑
                              </strong>
                              <span className="bill-specimen-tag">
                                强制醒目提示
                              </span>
                            </>
                          )}
                        </td>
                      </tr>
                      <tr>
                        <th>开户行名称 / 行号</th>
                        <td>
                          {accepted ? (
                            partyBankLine(acceptor)
                          ) : (
                            <span className="bill-specimen-muted">—</span>
                          )}
                        </td>
                        <th>能否转让</th>
                        <td>
                          {transferable ? (
                            <>
                              <strong>可转让</strong>{" "}
                              <span className="bill-specimen-muted">
                                ({bill.transferabilityMark ?? "EM00"})
                              </span>
                            </>
                          ) : (
                            <>
                              <span className="bill-specimen-stamp">
                                不得转让
                              </span>{" "}
                              <span className="bill-specimen-muted">
                                (EM01)
                              </span>
                            </>
                          )}
                          <span className="bill-specimen-tag">
                            &lt;BanEndrsmtMk&gt;
                          </span>
                        </td>
                      </tr>

                      <tr>
                        <th colSpan={2}>保证信息</th>
                        <td>
                          {guarantees.length > 0
                            ? guarantees
                                .map(
                                  (item) =>
                                    `${item.applicantName ?? "保证人"}（${item.date ?? "-"}）`,
                                )
                                .join("；")
                            : "—（无保证记载）"}
                        </td>
                        <th colSpan={2}>交易合同号</th>
                        <td className="mono bill-specimen-cell-small">
                          {tradeInfo?.contractNo ?? "—"}
                        </td>
                      </tr>
                      <tr>
                        <th colSpan={2}>能否拆分</th>
                        <td>
                          {splittable ? (
                            <>
                              <strong>可拆分</strong>（等分化票据包，支持找零支付）
                            </>
                          ) : (
                            <>
                              <strong className="bill-specimen-danger">
                                不可拆分
                              </strong>
                              （子票区间固定为 0，仅可整张流转）
                            </>
                          )}
                          <span className="bill-specimen-tag">&lt;SpltFlg&gt;</span>
                        </td>
                        <th colSpan={2}>当前持票人</th>
                        <td>
                          <strong>
                            {data.holder?.name ??
                              bill.currentHolderName ??
                              bill.currentHolderParticipantIdentifier ??
                              "-"}
                          </strong>
                          {discountBank?.name && (
                            <div className="bill-specimen-muted">
                              贴现机构：{discountBank.name}
                            </div>
                          )}
                        </td>
                      </tr>
                    </tbody>
                  </table>

                  <div className="bill-specimen-attach">
                    <div className="bill-specimen-attach-head">
                      <strong>
                        {appearance.title} · 票据附加信息（与票据正面同版连续展示）
                        <span className="bill-specimen-tag">同底色连续展板</span>
                      </strong>
                      <span className="bill-specimen-muted">
                        数据来源：CIM.025.001 / CIM.031 / 票据主档
                      </span>
                    </div>
                    <table className="bill-specimen-grid">
                      <colgroup>
                        <col style={{ width: "118px" }} />
                        <col style={{ width: "calc(50% - 118px)" }} />
                        <col style={{ width: "118px" }} />
                        <col style={{ width: "calc(50% - 118px)" }} />
                      </colgroup>
                      <tbody>
                        <tr>
                          <th>票据来源</th>
                          <td>
                            {BILL_SOURCE_LABELS[bill.billSource] ??
                              bill.billSource ??
                              "-"}
                          </td>
                          <th>贸易背景信息</th>
                          <td>{formatTradeInfoText(tradeInfo)}</td>
                        </tr>
                        <tr>
                          <th>风险与权利状态</th>
                          <td>
                            {formatRiskSummary(bill)}
                            {backEndorsement?.backEndorsed && (
                              <span
                                className="bill-specimen-back-stamp"
                                title={backEndorsement.legalNotice || ""}
                              >
                                ↺ 回头票 · {backEndorsement.primaryLabel}
                              </span>
                            )}
                          </td>
                          <th>追索范围 / 流通</th>
                          <td>
                            {RECOURSE_SCOPE_LABELS[bill.recourseScope] ??
                              bill.recourseScope ??
                              "—"}
                            {" · "}
                            {BILL_CIRCULATION_LABELS[bill.circulationFlag] ??
                              bill.circulationFlag ??
                              "-"}
                          </td>
                        </tr>
                        <tr>
                          <th>分包溯源</th>
                          <td>{formatSplitSourceText(bill)}</td>
                          <th>底色与票种口径</th>
                          <td>{appearance.paletteLabel}</td>
                        </tr>
                      </tbody>
                    </table>
                  </div>
                </section>
              )}

              {(viewMode === "back" || viewMode === "both") && (
                <section className={`bill-specimen-sheet ${appearance.theme}`}>
                  <div className="bill-specimen-guilloche" aria-hidden="true" />
                  <div className="bill-specimen-watermark" aria-hidden="true">
                    票据背面 · 历史流转轨迹
                  </div>

                  <div className="bill-specimen-back-head">
                    <div className="bill-specimen-muted">
                      显示日期：
                      <strong className="mono">{data.displayDate ?? "-"}</strong>
                    </div>
                    <div className="bill-specimen-head-center">
                      <h3>{appearance.title}（背面）</h3>
                      <div className="bill-specimen-head-subtitle">
                        历次背书、保证、质押、贴现与追索记载 · 延续正面同款底色
                        <span className="bill-specimen-tag">
                          &lt;HistoryInf&gt;
                        </span>
                      </div>
                    </div>
                    <div className="bill-specimen-back-meta mono">
                      <div>
                        包号：<strong>{officialPackageNo}</strong>
                      </div>
                      <div className="bill-specimen-muted">
                        子票区间：
                        <strong>
                          {splittable ? subrangeText : "0（不可拆分）"}
                        </strong>
                      </div>
                    </div>
                  </div>

                  {history.length === 0 ? (
                    <div className="bill-specimen-back-empty">
                      本票据当前尚未发生背书、保证、质押、贴现、提示付款或追索等背面记载行为。
                    </div>
                  ) : (
                    <div className="bill-specimen-history-list">
                      {history.map((item, idx) => (
                        <table
                          key={`${item.endorType}-${item.billBehaviorSeq ?? idx}`}
                          className="bill-specimen-grid"
                        >
                          <colgroup>
                            <col style={{ width: "32px" }} />
                            <col style={{ width: "116px" }} />
                            <col style={{ width: "calc(50% - 148px)" }} />
                            <col style={{ width: "116px" }} />
                            <col style={{ width: "calc(50% - 116px)" }} />
                          </colgroup>
                          <tbody>
                            <tr>
                              <th rowSpan={3} className="group-head">
                                第{idx + 1}手
                              </th>
                              <th>业务类型</th>
                              <td>
                                <strong>
                                  {ENDOR_TYPE_LABELS[item.endorType] ??
                                    item.endorType ??
                                    "-"}
                                </strong>
                                <span className="mono bill-specimen-muted">
                                  {" "}
                                  ({item.endorType})
                                </span>
                                <span className="bill-specimen-tag">
                                  &lt;EndorTp&gt;
                                </span>
                                {item.backEndorsed && (
                                  <span
                                    className="bill-specimen-back-stamp"
                                    title={item.backEndorseLegalHint || ""}
                                  >
                                    ↺ 回头背书 · {item.backEndorseLabel ?? "前手回流"}
                                  </span>
                                )}
                              </td>
                              <th>办理日期</th>
                              <td className="mono">{item.date ?? "-"}</td>
                            </tr>
                            <tr>
                              <th>转出 / 发起方</th>
                              <td>
                                <strong>{item.applicantName ?? "-"}</strong>
                                {item.applicantCode &&
                                  item.applicantCode !== item.applicantName && (
                                    <div className="mono bill-specimen-muted">
                                      {item.applicantCode}
                                    </div>
                                  )}
                              </td>
                              <th>接收 / 相对方</th>
                              <td>
                                <strong>{item.respondentName ?? "—"}</strong>
                                {item.respondentCode &&
                                  item.respondentCode !==
                                    item.respondentName && (
                                    <div className="mono bill-specimen-muted">
                                      {item.respondentCode}
                                    </div>
                                  )}
                              </td>
                            </tr>
                            <tr>
                              <th>应答 / 清算结果</th>
                              <td>
                                <strong>
                                  {SIGN_UP_LABELS[item.signUpMark] ??
                                    item.signUpMark ??
                                    "-"}
                                </strong>
                                {item.settlementResult && (
                                  <span className="bill-specimen-muted">
                                    {" · "}
                                    {SETTLEMENT_RESULT_LABELS[
                                      item.settlementResult
                                    ] ?? item.settlementResult}
                                  </span>
                                )}
                              </td>
                              <th>行为流水号</th>
                              <td className="mono">
                                {item.billBehaviorSeq ?? "-"}
                              </td>
                            </tr>
                          </tbody>
                        </table>
                      ))}
                    </div>
                  )}

                  <div className="bill-specimen-back-foot">
                    <span>
                      注：背面按 CIM.025 历史行为链时序展示已生效的终态记载；票据正面未展示承兑人时背面保持一致。
                    </span>
                    <span>共 {history.length} 条背面记载</span>
                  </div>
                </section>
              )}
            </>
          )}
        </div>
      </div>
    </div>,
    document.body,
  );
}
