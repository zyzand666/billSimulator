import { useEffect, useState } from "react";
import { DetailHint } from "../../components/DetailHint";
import { PaginationBar } from "../../components/PaginationBar";
import { StatusPill } from "../../components/StatusPill";
import {
  CHANNEL_STATUS_LABELS,
  ENTERPRISE_STATUS_LABELS,
  evaluateEnterpriseReadiness,
  formatDate,
  isAccountActive,
} from "./subjectLabels";

const ADVANCED_FILTER_KEYS = ["subjectIdentifier", "ticketAccountNo"];

const STATUS_CHIPS = [
  { key: "", countKey: "TOTAL", label: "全部", tone: "all" },
  { key: "ACTIVE", countKey: "ACTIVE", label: "有效", tone: "sent" },
  { key: "CANCELED", countKey: "CANCELED", label: "已注销", tone: "failed" },
];

export function EnterpriseMasterTab({
  enterprises,
  enterpriseTicketAccounts = {},
  enterpriseStatusSummary = {},
  subjectTotal,
  subjectPage,
  subjectPageSize,
  setSubjectPage,
  setSubjectPageSize,
  subjectFilters,
  updateSubjectFilter,
  applySubjectQuickFilter,
  resetSubjectFilters,
  subjectStats,
  channelByCode,
  readiness,
  sessionLabelOf,
  selectedEnterpriseId,
  focusedEnterpriseId,
  drawerOpen,
  onOpenEnterprise,
  onCopy,
  onQuickXml,
}) {
  const activeAdvancedCount = ADVANCED_FILTER_KEYS.filter((key) =>
    String(subjectFilters[key] ?? "").trim(),
  ).length;
  const [advancedExpanded, setAdvancedExpanded] = useState(
    () => activeAdvancedCount > 0,
  );

  useEffect(() => {
    if (activeAdvancedCount > 0) setAdvancedExpanded(true);
  }, [activeAdvancedCount]);

  const subjectRangeStart =
    subjectTotal === 0 ? 0 : subjectPage * subjectPageSize + 1;
  const subjectRangeEnd = Math.min(
    (subjectPage + 1) * subjectPageSize,
    subjectTotal,
  );

  return (
    <div className="panel message-panel subject-full-panel">
      <div
        className={`message-filter-bar collapsible subject-filter-bar${
          advancedExpanded ? " is-expanded" : ""
        }`}
      >
        <label className="filter-field" htmlFor="subject-channel-code">
          <span>渠道</span>
          <input
            id="subject-channel-code"
            className="mono"
            value={subjectFilters.channelCode}
            onChange={(event) =>
              updateSubjectFilter("channelCode", event.target.value)
            }
            placeholder="如 100596"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="subject-customer-name">
          <span>企业名称</span>
          <input
            id="subject-customer-name"
            value={subjectFilters.customerName}
            onChange={(event) =>
              updateSubjectFilter("customerName", event.target.value)
            }
            placeholder="支持模糊查询"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="subject-soc-code">
          <span>统一社会信用代码</span>
          <input
            id="subject-soc-code"
            className="mono"
            value={subjectFilters.socCode}
            onChange={(event) =>
              updateSubjectFilter("socCode", event.target.value)
            }
            placeholder="支持模糊查询"
            autoComplete="off"
          />
        </label>

        {advancedExpanded && (
          <>
            <label className="filter-field" htmlFor="subject-identifier">
              <span>业务主体识别码</span>
              <input
                id="subject-identifier"
                className="mono"
                value={subjectFilters.subjectIdentifier}
                onChange={(event) =>
                  updateSubjectFilter("subjectIdentifier", event.target.value)
                }
                placeholder="支持模糊查询"
                autoComplete="off"
              />
            </label>
            <label className="filter-field" htmlFor="subject-ticket-account">
              <span>票据账户</span>
              <input
                id="subject-ticket-account"
                className="mono"
                value={subjectFilters.ticketAccountNo}
                onChange={(event) =>
                  updateSubjectFilter("ticketAccountNo", event.target.value)
                }
                placeholder="支持模糊查询"
                autoComplete="off"
              />
            </label>
          </>
        )}

        <div className="filter-bar-actions">
          <button
            type="button"
            className={`filter-more-toggle${
              activeAdvancedCount > 0 ? " has-active" : ""
            }`}
            aria-expanded={advancedExpanded}
            onClick={() => setAdvancedExpanded((current) => !current)}
          >
            {advancedExpanded ? "收起" : "展开"}
            {!advancedExpanded && activeAdvancedCount > 0 && (
              <span className="filter-more-count">{activeAdvancedCount}</span>
            )}
            <span className="filter-more-caret" aria-hidden="true">
              {advancedExpanded ? "▴" : "▾"}
            </span>
          </button>
          <button
            type="button"
            className="ghost filter-reset"
            onClick={() => resetSubjectFilters()}
          >
            重置筛选
          </button>
        </div>
      </div>

      <div className="subject-toolbar-row">
        <div
          className="downlink-status-chips"
          role="group"
          aria-label="企业状态快捷筛选"
        >
          {STATUS_CHIPS.map((chip) => {
            const active = (subjectFilters.customerStatus ?? "") === chip.key;
            const count =
              chip.countKey === "TOTAL"
                ? Number(enterpriseStatusSummary.TOTAL ?? subjectTotal)
                : Number(enterpriseStatusSummary[chip.countKey] ?? 0);
            return (
              <button
                key={chip.key || "ALL"}
                type="button"
                aria-pressed={active}
                className={`downlink-status-chip ${chip.tone}${
                  active ? " is-active" : ""
                }`}
                onClick={() =>
                  applySubjectQuickFilter({
                    customerStatus:
                      chip.key === "" ? "" : active ? "" : chip.key,
                  })
                }
              >
                <span>{chip.label}</span>
                <strong>{count}</strong>
              </button>
            );
          })}
        </div>
        <span className="subject-toolbar-meta">
          共 {subjectTotal} 家企业 · 渠道 {subjectStats.channelsCount ?? 0} ·
          机构 {subjectStats.branchesCount ?? 0} · 交易员{" "}
          {subjectStats.tradersCount ?? 0}
        </span>
      </div>

      {!drawerOpen && enterprises.length > 0 && (
        <DetailHint label="企业报备详情、联调体检与 XML 片段" />
      )}

      <div className="table-wrap" data-scroll-key="subject-master">
        <table>
          <thead>
            <tr>
              <th>报备日期</th>
              <th>渠道</th>
              <th>企业名称 / 标识</th>
              <th>票据账户</th>
              <th>联调体检</th>
              <th>渠道状态</th>
              <th>企业状态</th>
              <th>快捷</th>
            </tr>
          </thead>
          <tbody>
            {enterprises.map((enterprise) => {
              const channel = channelByCode.get(enterprise.businessChannelCode);
              const channelReadiness =
                readiness?.channels?.[enterprise.businessChannelCode] ?? null;
              const rowAccounts =
                enterpriseTicketAccounts[String(enterprise.id)] ??
                enterpriseTicketAccounts[enterprise.id] ??
                [];
              const primaryTicket =
                rowAccounts.find((a) => isAccountActive(a.accountStatus)) ??
                rowAccounts[0] ??
                null;
              const check = evaluateEnterpriseReadiness({
                enterprise,
                channel,
                channelReadiness,
                gates: readiness?.gates ?? {},
                ticketAccounts: rowAccounts,
              });
              const tipText = [
                ...check.blockers.map((i) => i.text),
                ...check.warnings.map((i) => i.text),
              ].join("；");

              return (
                <tr
                  key={enterprise.id}
                  data-enterprise-id={enterprise.id}
                  className={[
                    enterprise.id === selectedEnterpriseId ? "selected" : "",
                    enterprise.id === focusedEnterpriseId ? "is-focused" : "",
                  ]
                    .filter(Boolean)
                    .join(" ")}
                  onClick={() => onOpenEnterprise(enterprise.id)}
                >
                  <td className="mono">{formatDate(enterprise.reportedDate)}</td>
                  <td>
                    <span className="subject-copy-line">
                      <strong className="mono">
                        {enterprise.businessChannelCode}
                      </strong>
                      <button
                        type="button"
                        className="subject-copy-btn"
                        title="复制渠道代码"
                        onClick={(event) => {
                          event.stopPropagation();
                          onCopy(enterprise.businessChannelCode, "渠道代码");
                        }}
                      >
                        复制
                      </button>
                    </span>
                    <small>{channel?.channelName ?? "未登记渠道名称"}</small>
                    <small className="subject-session-note">
                      会话：{sessionLabelOf(enterprise.businessChannelCode)}
                    </small>
                  </td>
                  <td className="subject-enterprise-cell">
                    <strong>{enterprise.customerName}</strong>
                    <div className="subject-id-row">
                      <span className="mono" title="统一社会信用代码">
                        {enterprise.socCode}
                      </span>
                      <button
                        type="button"
                        className="subject-copy-btn"
                        title="复制统一社会信用代码"
                        onClick={(event) => {
                          event.stopPropagation();
                          onCopy(enterprise.socCode, "社会信用代码");
                        }}
                      >
                        复制
                      </button>
                    </div>
                    <small className="mono subject-sub-id" title="业务主体识别码">
                      识别码 {enterprise.subjectIdentifier}
                    </small>
                  </td>
                  <td>
                    {primaryTicket ? (
                      <>
                        <span className="subject-copy-line">
                          <span className="mono">{primaryTicket.accountNo}</span>
                          <button
                            type="button"
                            className="subject-copy-btn"
                            title="复制票据账户"
                            onClick={(event) => {
                              event.stopPropagation();
                              onCopy(primaryTicket.accountNo, "票据账号");
                            }}
                          >
                            复制
                          </button>
                        </span>
                        <small>共 {rowAccounts.length} 个票据账户</small>
                      </>
                    ) : (
                      <span className="muted">无票据账户</span>
                    )}
                  </td>
                  <td>
                    <span
                      className={`subject-check-pill is-${check.level}`}
                      title={tipText || "渠道与企业主数据均就绪"}
                    >
                      {check.level === "ok"
                        ? "✓ 可办业务"
                        : check.level === "error"
                          ? `✕ ${check.blockers.length} 项阻断`
                          : `▲ ${check.warnings.length} 项提醒`}
                    </span>
                  </td>
                  <td>
                    {channel ? (
                      <StatusPill
                        value={channel.channelStatus}
                        labels={CHANNEL_STATUS_LABELS}
                      />
                    ) : (
                      <span className="muted">-</span>
                    )}
                  </td>
                  <td>
                    <StatusPill
                      value={enterprise.customerStatus}
                      labels={ENTERPRISE_STATUS_LABELS}
                    />
                  </td>
                  <td>
                    <button
                      type="button"
                      className="ghost subject-row-xml-btn"
                      title="预览并复制该企业的 XML 参与者片段"
                      onClick={(event) => {
                        event.stopPropagation();
                        onQuickXml(enterprise, rowAccounts);
                      }}
                    >
                      XML
                    </button>
                  </td>
                </tr>
              );
            })}
            {enterprises.length === 0 && (
              <tr>
                <td colSpan="8" className="empty">
                  没有匹配的企业报备记录
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <PaginationBar
        total={subjectTotal}
        page={subjectPage}
        pageSize={subjectPageSize}
        onPageChange={setSubjectPage}
        onPageSizeChange={(size) => {
          setSubjectPageSize(size);
          setSubjectPage(0);
        }}
      >
        <span>共 {subjectTotal} 条</span>
        <small>
          当前 {subjectRangeStart}-{subjectRangeEnd} · 有效结算账户{" "}
          {subjectStats.activeSettlementAccountsCount ?? 0}
        </small>
      </PaginationBar>
    </div>
  );
}
