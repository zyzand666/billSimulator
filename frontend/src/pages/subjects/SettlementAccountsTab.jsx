import { useEffect } from "react";
import { DetailHint } from "../../components/DetailHint";
import { PaginationBar } from "../../components/PaginationBar";
import { SideDrawer } from "../../components/SideDrawer";
import { StatusPill } from "../../components/StatusPill";
import { EMPTY_SETTLEMENT_ACCOUNT_FILTERS } from "../../constants/filters";
import {
  ACCOUNT_STATUS_LABELS,
  formatDate,
  formatFlag,
  SETTLEMENT_ACCOUNT_TYPE_LABELS,
} from "./subjectLabels";

export function SettlementAccountsTab({
  settlementAccounts,
  settlementAccountTotal,
  settlementAccountPage,
  settlementAccountPageSize,
  setSettlementAccountPage,
  setSettlementAccountPageSize,
  settlementAccountFilters,
  updateSettlementAccountFilter,
  setSettlementAccountFilters,
  selectedSettlementId,
  setSelectedSettlementId,
  enterpriseById,
  onOpenEnterprise,
  onCopy,
}) {
  useEffect(() => {
    setSelectedSettlementId(null);
  }, [settlementAccountPage, settlementAccountFilters, setSelectedSettlementId]);

  const selectedSettlement =
    settlementAccounts.find((account) => account.id === selectedSettlementId) ??
    null;

  const settlementRangeStart =
    settlementAccountTotal === 0
      ? 0
      : settlementAccountPage * settlementAccountPageSize + 1;
  const settlementRangeEnd = Math.min(
    (settlementAccountPage + 1) * settlementAccountPageSize,
    settlementAccountTotal,
  );

  return (
    <>
      <div className="panel message-panel subject-full-panel">
        <div className="message-filter-bar settlement-filter-bar subject-filter-bar">
          <label className="filter-field" htmlFor="settlement-channel-code">
            <span>渠道</span>
            <input
              id="settlement-channel-code"
              className="mono"
              value={settlementAccountFilters.channelCode}
              onChange={(event) =>
                updateSettlementAccountFilter("channelCode", event.target.value)
              }
              placeholder="如 100597"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="settlement-account-no">
            <span>账号</span>
            <input
              id="settlement-account-no"
              className="mono"
              value={settlementAccountFilters.accountNo}
              onChange={(event) =>
                updateSettlementAccountFilter("accountNo", event.target.value)
              }
              placeholder="支持模糊查询"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="settlement-account-name">
            <span>账号名称</span>
            <input
              id="settlement-account-name"
              value={settlementAccountFilters.accountName}
              onChange={(event) =>
                updateSettlementAccountFilter("accountName", event.target.value)
              }
              placeholder="支持模糊查询"
              autoComplete="off"
            />
          </label>
          <button
            type="button"
            className="ghost filter-reset"
            onClick={() => {
              setSettlementAccountFilters({
                ...EMPTY_SETTLEMENT_ACCOUNT_FILTERS,
              });
              setSettlementAccountPage(0);
            }}
          >
            重置筛选
          </button>
        </div>

        {!selectedSettlement && settlementAccounts.length > 0 && (
          <DetailHint label="结算账户详情、代理人信息与所属企业入口" />
        )}

        <div className="table-wrap" data-scroll-key="subject-settlement">
          <table>
            <thead>
              <tr>
                <th>渠道</th>
                <th>账号</th>
                <th>账号名称</th>
                <th>开户行</th>
                <th>账户类型</th>
                <th>状态</th>
                <th>有效期</th>
              </tr>
            </thead>
            <tbody>
              {settlementAccounts.map((account) => (
                <tr
                  key={account.id}
                  className={
                    account.id === selectedSettlementId ? "selected" : ""
                  }
                  onClick={() => setSelectedSettlementId(account.id)}
                >
                  <td>
                    <strong className="mono">
                      {account.businessChannelCode ?? "-"}
                    </strong>
                  </td>
                  <td>
                    <span className="subject-copy-line">
                      <span className="mono">{account.accountNo}</span>
                      <button
                        type="button"
                        className="subject-copy-btn"
                        title="复制结算账号"
                        onClick={(event) => {
                          event.stopPropagation();
                          onCopy(account.accountNo, "结算账号");
                        }}
                      >
                        复制
                      </button>
                    </span>
                  </td>
                  <td>{account.accountName ?? "-"}</td>
                  <td>
                    <span className="subject-copy-line">
                      <span className="mono">{account.openBankId ?? "-"}</span>
                      {account.openBankId && (
                        <button
                          type="button"
                          className="subject-copy-btn"
                          title="复制开户行号"
                          onClick={(event) => {
                            event.stopPropagation();
                            onCopy(account.openBankId, "开户行号");
                          }}
                        >
                          复制
                        </button>
                      )}
                    </span>
                  </td>
                  <td>
                    {SETTLEMENT_ACCOUNT_TYPE_LABELS[account.accountType] ??
                      account.accountType ??
                      "-"}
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
              {settlementAccounts.length === 0 && (
                <tr>
                  <td colSpan="7" className="empty">
                    暂无结算账户
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <PaginationBar
          total={settlementAccountTotal}
          page={settlementAccountPage}
          pageSize={settlementAccountPageSize}
          onPageChange={setSettlementAccountPage}
          onPageSizeChange={(size) => {
            setSettlementAccountPageSize(size);
            setSettlementAccountPage(0);
          }}
        >
          <span>共 {settlementAccountTotal} 条</span>
          <small>
            当前 {settlementRangeStart}-{settlementRangeEnd}
          </small>
        </PaginationBar>
      </div>

      <SideDrawer
        open={Boolean(selectedSettlement)}
        title="结算账户详情"
        subtitle={
          selectedSettlement
            ? `结算账户 #${selectedSettlement.id} · ${selectedSettlement.accountNo}`
            : null
        }
        hint="按 Esc 关闭抽屉；可一键复制账号/开户行号或跳转到所属企业报备"
        resetKey={selectedSettlement?.id ?? null}
        onClose={() => setSelectedSettlementId(null)}
      >
        {selectedSettlement && (
          <div className="subject-drawer-section-stack">
            <div className="subject-drawer-top-strip">
              <div>
                <strong className="mono">{selectedSettlement.accountNo}</strong>
                <div className="muted">
                  {selectedSettlement.accountName ?? "未登记账户名称"}
                </div>
              </div>
              <StatusPill
                value={selectedSettlement.accountStatus}
                labels={ACCOUNT_STATUS_LABELS}
              />
            </div>

            <div className="subject-drawer-actions">
              <button
                type="button"
                className="primary"
                onClick={() => {
                  const enterpriseId = selectedSettlement.enterpriseId;
                  setSelectedSettlementId(null);
                  onOpenEnterprise(enterpriseId, { locateInList: true });
                }}
              >
                查看所属企业 →
              </button>
              <button
                type="button"
                className="ghost"
                onClick={() => onCopy(selectedSettlement.accountNo, "结算账号")}
              >
                复制账号
              </button>
              {selectedSettlement.openBankId && (
                <button
                  type="button"
                  className="ghost"
                  onClick={() =>
                    onCopy(selectedSettlement.openBankId, "开户行号")
                  }
                >
                  复制开户行号
                </button>
              )}
            </div>

            <div className="detail-section-title">
              <h3>账户主数据</h3>
            </div>
            <dl className="metadata subject-detail-metadata">
              <div className="subject-metadata-wide">
                <dt>所属企业</dt>
                <dd>
                  {selectedSettlement.enterpriseName ??
                    enterpriseById.get(selectedSettlement.enterpriseId)
                      ?.customerName ??
                    `企业 #${selectedSettlement.enterpriseId}`}
                </dd>
              </div>
              <div>
                <dt>业务渠道</dt>
                <dd className="mono">
                  {selectedSettlement.businessChannelCode ?? "-"}
                </dd>
              </div>
              <div>
                <dt>开户行</dt>
                <dd className="mono">{selectedSettlement.openBankId ?? "-"}</dd>
              </div>
              <div>
                <dt>账户类型</dt>
                <dd>
                  {SETTLEMENT_ACCOUNT_TYPE_LABELS[
                    selectedSettlement.accountType
                  ] ??
                    selectedSettlement.accountType ??
                    "-"}
                </dd>
              </div>
              <div>
                <dt>备用清算</dt>
                <dd>{formatFlag(selectedSettlement.backupClearingFlag)}</dd>
              </div>
              <div>
                <dt>登记日期</dt>
                <dd className="mono">
                  {formatDate(selectedSettlement.registrationDate)}
                </dd>
              </div>
              <div>
                <dt>生效日期</dt>
                <dd className="mono">
                  {formatDate(selectedSettlement.effectiveFrom)}
                </dd>
              </div>
              <div>
                <dt>失效日期</dt>
                <dd className="mono">
                  {formatDate(selectedSettlement.effectiveTo)}
                </dd>
              </div>
            </dl>

            <div className="detail-section-title">
              <h3>代理人信息</h3>
            </div>
            <dl className="metadata subject-detail-metadata">
              <div>
                <dt>代理人姓名</dt>
                <dd>{selectedSettlement.agentName ?? "-"}</dd>
              </div>
              <div>
                <dt>联系电话</dt>
                <dd>{selectedSettlement.agentPhone ?? "-"}</dd>
              </div>
              <div>
                <dt>证件类型</dt>
                <dd>{selectedSettlement.agentDocType ?? "-"}</dd>
              </div>
              <div>
                <dt>证件号码</dt>
                <dd className="mono">{selectedSettlement.agentDocNo ?? "-"}</dd>
              </div>
            </dl>
          </div>
        )}
      </SideDrawer>
    </>
  );
}
