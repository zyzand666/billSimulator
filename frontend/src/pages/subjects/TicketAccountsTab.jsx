import { DetailHint } from "../../components/DetailHint";
import { PaginationBar } from "../../components/PaginationBar";
import { StatusPill } from "../../components/StatusPill";
import { EMPTY_TICKET_ACCOUNT_FILTERS } from "../../constants/filters";
import { ACCOUNT_STATUS_LABELS, formatDate } from "./subjectLabels";

export function TicketAccountsTab({
  ticketAccounts,
  ticketAccountTotal,
  ticketAccountPage,
  ticketAccountPageSize,
  setTicketAccountPage,
  setTicketAccountPageSize,
  ticketAccountFilters,
  updateTicketAccountFilter,
  setTicketAccountFilters,
  onOpenEnterprise,
  onCopy,
}) {
  const ticketRangeStart =
    ticketAccountTotal === 0
      ? 0
      : ticketAccountPage * ticketAccountPageSize + 1;
  const ticketRangeEnd = Math.min(
    (ticketAccountPage + 1) * ticketAccountPageSize,
    ticketAccountTotal,
  );

  return (
    <div className="panel message-panel subject-full-panel">
      <div className="message-filter-bar event-filter-bar subject-filter-bar">
        <label className="filter-field" htmlFor="ticket-channel-code">
          <span>渠道</span>
          <input
            id="ticket-channel-code"
            className="mono"
            value={ticketAccountFilters.channelCode}
            onChange={(event) =>
              updateTicketAccountFilter("channelCode", event.target.value)
            }
            placeholder="如 100596"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="ticket-account-no">
          <span>票据账户</span>
          <input
            id="ticket-account-no"
            className="mono"
            value={ticketAccountFilters.accountNo}
            onChange={(event) =>
              updateTicketAccountFilter("accountNo", event.target.value)
            }
            placeholder="支持模糊查询"
            autoComplete="off"
          />
        </label>
        <label className="filter-field" htmlFor="ticket-enterprise-name">
          <span>所属企业</span>
          <input
            id="ticket-enterprise-name"
            value={ticketAccountFilters.enterpriseName}
            onChange={(event) =>
              updateTicketAccountFilter("enterpriseName", event.target.value)
            }
            placeholder="支持模糊查询"
            autoComplete="off"
          />
        </label>
        <button
          type="button"
          className="ghost filter-reset"
          onClick={() => {
            setTicketAccountFilters({ ...EMPTY_TICKET_ACCOUNT_FILTERS });
            setTicketAccountPage(0);
          }}
        >
          重置筛选
        </button>
      </div>

      {ticketAccounts.length > 0 && (
        <DetailHint label="所属企业报备详情并定位高亮该企业" />
      )}

      <div className="table-wrap" data-scroll-key="subject-ticket">
        <table>
          <thead>
            <tr>
              <th>渠道</th>
              <th>票据账户</th>
              <th>所属企业</th>
              <th>统一社会信用代码</th>
              <th>状态</th>
              <th>有效期</th>
            </tr>
          </thead>
          <tbody>
            {ticketAccounts.map((account) => (
              <tr
                key={account.id}
                onClick={() =>
                  onOpenEnterprise(account.enterpriseId, {
                    locateInList: true,
                  })
                }
              >
                <td>
                  <strong className="mono">
                    {account.businessChannelCode ?? "-"}
                  </strong>
                </td>
                <td>
                  <span className="subject-copy-line">
                    <strong className="mono">{account.accountNo}</strong>
                    <button
                      type="button"
                      className="subject-copy-btn"
                      title="复制票据账号"
                      onClick={(event) => {
                        event.stopPropagation();
                        onCopy(account.accountNo, "票据账号");
                      }}
                    >
                      复制
                    </button>
                  </span>
                </td>
                <td>{account.enterpriseName ?? "-"}</td>
                <td>
                  {account.socCode ? (
                    <span className="subject-copy-line">
                      <span className="mono">{account.socCode}</span>
                      <button
                        type="button"
                        className="subject-copy-btn"
                        title="复制社会信用代码"
                        onClick={(event) => {
                          event.stopPropagation();
                          onCopy(account.socCode, "社会信用代码");
                        }}
                      >
                        复制
                      </button>
                    </span>
                  ) : (
                    "-"
                  )}
                </td>
                <td>
                  <StatusPill
                    value={account.accountStatus}
                    labels={ACCOUNT_STATUS_LABELS}
                  />
                </td>
                <td className="mono">
                  {formatDate(account.effectiveFrom)} ~{" "}
                  {formatDate(account.effectiveTo)}
                </td>
              </tr>
            ))}
            {ticketAccounts.length === 0 && (
              <tr>
                <td colSpan="6" className="empty">
                  没有匹配的票据账户
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <PaginationBar
        total={ticketAccountTotal}
        page={ticketAccountPage}
        pageSize={ticketAccountPageSize}
        onPageChange={setTicketAccountPage}
        onPageSizeChange={(size) => {
          setTicketAccountPageSize(size);
          setTicketAccountPage(0);
        }}
      >
        <span>共 {ticketAccountTotal} 条</span>
        <small>
          当前 {ticketRangeStart}-{ticketRangeEnd}
        </small>
      </PaginationBar>
    </div>
  );
}
