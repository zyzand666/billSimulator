import { useEffect, useMemo, useState } from "react";
import { DetailHint } from "../../components/DetailHint";
import { PaginationBar } from "../../components/PaginationBar";
import { SideDrawer } from "../../components/SideDrawer";
import { StatusPill } from "../../components/StatusPill";
import { TimeCell } from "../../components/TimeCell";
import {
  BRANCH_CHANGE_TYPE_LABELS,
  BRANCH_STATUS_LABELS,
  BRANCH_TYPE_LABELS,
  CHANNEL_STATUS_LABELS,
  CORPORATE_CLASS_LABELS,
  formatDate,
  isBranchActive,
  isBranchCanceled,
  isBranchInactive,
  PROVINCE_LABELS,
  RELATION_STATUS_LABELS,
  RELATION_TYPE_LABELS,
  resolveBranchStatus,
  TRADER_STATUS_LABELS,
  USER_ROLE_LABELS,
  USER_TYPE_LABELS,
} from "./subjectLabels";

const EMPTY_BRANCH_FILTERS = {
  channelCode: "",
  participantCode: "",
  keyword: "",
  status: "",
};

function makeBranchKey(branch) {
  if (!branch) return "";
  return `${branch.businessChannelCode ?? ""}:${branch.participantCode ?? ""}`;
}

function matchesStatusFilter(status, filter) {
  if (!filter) return true;
  if (filter === "ACTIVE") return isBranchActive(status);
  if (filter === "INACTIVE") return isBranchInactive(status);
  if (filter === "CANCELED") return isBranchCanceled(status);
  return status === filter;
}

export function BranchParticipantsTab({
  branches = [],
  traders = [],
  relations = [],
  channelByCode,
  branchNameByCode,
  initialChannelFilter = "",
  initialChannelFilterSeq = 0,
  initialBranchKey = "",
  initialBranchSeq = 0,
  onOpenChannelDiagnostic,
  onShowEnterprisesByChannel,
  onOpenHistoryForBranch,
  onPreviewBranchXml,
  onCopy,
}) {
  const [filters, setFilters] = useState(EMPTY_BRANCH_FILTERS);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const [selectedBranchKey, setSelectedBranchKey] = useState("");

  useEffect(() => {
    if (!initialChannelFilterSeq) return;
    setFilters({
      ...EMPTY_BRANCH_FILTERS,
      channelCode: initialChannelFilter,
    });
    setPage(0);
    setSelectedBranchKey("");
  }, [initialChannelFilter, initialChannelFilterSeq]);

  useEffect(() => {
    if (!initialBranchSeq || !initialBranchKey) return;
    setSelectedBranchKey(initialBranchKey);
  }, [initialBranchKey, initialBranchSeq]);

  const tradersByBranch = useMemo(() => {
    const map = new Map();
    for (const trader of traders) {
      const key = trader.participantCode;
      if (!key) continue;
      if (!map.has(key)) map.set(key, []);
      map.get(key).push(trader);
    }
    return map;
  }, [traders]);

  const relationsByBranch = useMemo(() => {
    const map = new Map();
    for (const relation of relations) {
      const codes = [
        relation.original_participant_code,
        relation.current_participant_code,
      ].filter(Boolean);
      for (const code of codes) {
        if (!map.has(code)) map.set(code, []);
        const list = map.get(code);
        if (!list.includes(relation)) list.push(relation);
      }
    }
    return map;
  }, [relations]);

  const filteredBranches = useMemo(() => {
    const ch = filters.channelCode.trim().toLowerCase();
    const code = filters.participantCode.trim().toLowerCase();
    const kw = filters.keyword.trim().toLowerCase();
    const st = filters.status;
    return branches.filter((branch) => {
      if (
        ch &&
        !String(branch.businessChannelCode ?? "")
          .toLowerCase()
          .includes(ch)
      ) {
        return false;
      }
      if (
        code &&
        !String(branch.participantCode ?? "")
          .toLowerCase()
          .includes(code)
      ) {
        return false;
      }
      if (kw) {
        const haystack = [
          branch.fullNameZh,
          branch.shortNameZh,
          branch.fullNameEn,
          branch.shortNameEn,
          branch.systemBankCode,
          branch.socCode,
          channelByCode?.get(branch.businessChannelCode)?.channelName,
        ]
          .filter(Boolean)
          .join(" ")
          .toLowerCase();
        if (!haystack.includes(kw)) return false;
      }
      if (!matchesStatusFilter(resolveBranchStatus(branch), st)) {
        return false;
      }
      return true;
    });
  }, [branches, channelByCode, filters]);

  const statusSummary = useMemo(() => {
    let active = 0;
    let inactive = 0;
    let canceled = 0;
    for (const branch of filteredBranches) {
      const status = resolveBranchStatus(branch);
      if (isBranchActive(status)) active += 1;
      else if (isBranchInactive(status)) inactive += 1;
      else if (isBranchCanceled(status)) canceled += 1;
    }
    return {
      total: filteredBranches.length,
      active,
      inactive,
      canceled,
    };
  }, [filteredBranches]);

  const total = filteredBranches.length;
  const maxPage = Math.max(0, Math.ceil(total / pageSize) - 1);
  const safePage = Math.min(page, maxPage);

  useEffect(() => {
    if (page !== safePage) setPage(safePage);
  }, [page, safePage]);

  const pagedBranches = useMemo(
    () =>
      filteredBranches.slice(
        safePage * pageSize,
        safePage * pageSize + pageSize,
      ),
    [filteredBranches, pageSize, safePage],
  );

  const selectedIndex = useMemo(
    () =>
      selectedBranchKey
        ? filteredBranches.findIndex(
            (branch) => makeBranchKey(branch) === selectedBranchKey,
          )
        : -1,
    [filteredBranches, selectedBranchKey],
  );

  const selectedBranch = useMemo(() => {
    if (!selectedBranchKey) return null;
    if (selectedIndex >= 0) return filteredBranches[selectedIndex];
    return (
      branches.find((branch) => makeBranchKey(branch) === selectedBranchKey) ??
      null
    );
  }, [branches, filteredBranches, selectedBranchKey, selectedIndex]);

  const selectedChannel = selectedBranch
    ? channelByCode?.get(selectedBranch.businessChannelCode) ?? null
    : null;
  const selectedTraders = selectedBranch
    ? tradersByBranch.get(selectedBranch.participantCode) ?? []
    : [];
  const selectedRelations = selectedBranch
    ? relationsByBranch.get(selectedBranch.participantCode) ?? []
    : [];

  const updateFilter = (field, value) => {
    setFilters((current) => ({ ...current, [field]: value }));
    setPage(0);
  };

  const resetFilters = () => {
    setFilters({ ...EMPTY_BRANCH_FILTERS });
    setPage(0);
  };

  const stepSelectedBranch = (delta) => {
    if (selectedIndex < 0) return;
    const next = filteredBranches[selectedIndex + delta];
    if (next) setSelectedBranchKey(makeBranchKey(next));
  };

  const rangeStart = total === 0 ? 0 : safePage * pageSize + 1;
  const rangeEnd = Math.min((safePage + 1) * pageSize, total);

  return (
    <>
      <div className="panel message-panel subject-full-panel">
        <div className="message-filter-bar branch-filter-bar subject-filter-bar">
          <label className="filter-field" htmlFor="branch-channel-code">
            <span>所属渠道</span>
            <input
              id="branch-channel-code"
              className="mono"
              value={filters.channelCode}
              onChange={(event) =>
                updateFilter("channelCode", event.target.value)
              }
              placeholder="如 100596"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="branch-participant-code">
            <span>机构参与者代码</span>
            <input
              id="branch-participant-code"
              className="mono"
              value={filters.participantCode}
              onChange={(event) =>
                updateFilter("participantCode", event.target.value)
              }
              placeholder="9 位机构号，模糊查询"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="branch-keyword">
            <span>机构名称 / 行号</span>
            <input
              id="branch-keyword"
              value={filters.keyword}
              onChange={(event) => updateFilter("keyword", event.target.value)}
              placeholder="名称、大额行号或信用代码"
              autoComplete="off"
            />
          </label>
          <label className="filter-field" htmlFor="branch-status-filter">
            <span>机构状态</span>
            <select
              id="branch-status-filter"
              value={filters.status}
              onChange={(event) => updateFilter("status", event.target.value)}
            >
              <option value="">全部状态</option>
              <option value="ACTIVE">有效（ST01 / ACTIVE）</option>
              <option value="INACTIVE">停用（ST02 / INACTIVE）</option>
              <option value="CANCELED">已注销（ST03 / CANCELED）</option>
            </select>
          </label>
          <button
            type="button"
            className="ghost filter-reset"
            onClick={resetFilters}
          >
            重置筛选
          </button>
        </div>

        <div className="subject-branch-summary-bar">
          <span>
            机构参与者 <strong>{statusSummary.total}</strong> 家
          </span>
          <span className="subject-branch-summary-dot">·</span>
          <span>
            有效 <strong>{statusSummary.active}</strong>
          </span>
          {statusSummary.inactive > 0 && (
            <>
              <span className="subject-branch-summary-dot">·</span>
              <span>
                停用 <strong>{statusSummary.inactive}</strong>
              </span>
            </>
          )}
          {statusSummary.canceled > 0 && (
            <>
              <span className="subject-branch-summary-dot">·</span>
              <span>
                已注销 <strong>{statusSummary.canceled}</strong>
              </span>
            </>
          )}
          <span className="subject-branch-summary-dot">·</span>
          <span>
            交易员总计 <strong>{traders.length}</strong> 名
          </span>
        </div>

        {!selectedBranch && pagedBranches.length > 0 && (
          <DetailHint label="机构参与者完整主数据、交易/托管账户状态、下属交易员与承接关系" />
        )}

        <div className="table-wrap" data-scroll-key="subject-branch">
          <table>
            <thead>
              <tr>
                <th>所属渠道</th>
                <th>机构参与者代码</th>
                <th>机构名称</th>
                <th>机构类型 / 法人属性</th>
                <th>大额行号</th>
                <th>机构状态</th>
                <th>交易 / 托管账户</th>
                <th>交易员</th>
              </tr>
            </thead>
            <tbody>
              {pagedBranches.map((branch) => {
                const key = makeBranchKey(branch);
                const channel = channelByCode?.get(branch.businessChannelCode);
                const status = resolveBranchStatus(branch);
                const branchTraders =
                  tradersByBranch.get(branch.participantCode) ?? [];
                const branchTypeLabel =
                  BRANCH_TYPE_LABELS[branch.branchType] ??
                  branch.branchType ??
                  "-";
                const corpLabel =
                  CORPORATE_CLASS_LABELS[branch.corporateClass] ??
                  branch.corporateClass ??
                  "-";

                return (
                  <tr
                    key={key}
                    data-branch-key={key}
                    className={key === selectedBranchKey ? "selected" : ""}
                    onClick={() => setSelectedBranchKey(key)}
                  >
                    <td>
                      <span className="subject-copy-line">
                        <strong className="mono">
                          {branch.businessChannelCode ?? "-"}
                        </strong>
                        {branch.businessChannelCode && (
                          <button
                            type="button"
                            className="subject-copy-btn"
                            title="复制渠道代码"
                            onClick={(event) => {
                              event.stopPropagation();
                              onCopy(branch.businessChannelCode, "渠道代码");
                            }}
                          >
                            复制
                          </button>
                        )}
                      </span>
                      {channel?.channelName && (
                        <small className="subject-table-sub">
                          {channel.channelName}
                        </small>
                      )}
                    </td>
                    <td>
                      <span className="subject-copy-line">
                        <strong className="mono">
                          {branch.participantCode ?? "-"}
                        </strong>
                        {branch.participantCode && (
                          <button
                            type="button"
                            className="subject-copy-btn"
                            title="复制 9 位机构参与者代码"
                            onClick={(event) => {
                              event.stopPropagation();
                              onCopy(branch.participantCode, "机构参与者代码");
                            }}
                          >
                            复制
                          </button>
                        )}
                      </span>
                    </td>
                    <td>
                      <div>
                        <strong>
                          {branch.fullNameZh ||
                            branch.shortNameZh ||
                            "未登记机构名称"}
                        </strong>
                      </div>
                      {branch.shortNameZh &&
                        branch.shortNameZh !== branch.fullNameZh && (
                          <small className="subject-table-sub">
                            简称：{branch.shortNameZh}
                          </small>
                        )}
                    </td>
                    <td>
                      <div>{branchTypeLabel}</div>
                      <small className="subject-table-sub">
                        {branch.branchClass ? `类别 ${branch.branchClass} · ` : ""}
                        {corpLabel}
                      </small>
                    </td>
                    <td>
                      <span className="subject-copy-line">
                        <span className="mono">
                          {branch.systemBankCode || "-"}
                        </span>
                        {branch.systemBankCode && (
                          <button
                            type="button"
                            className="subject-copy-btn"
                            title="复制大额行号"
                            onClick={(event) => {
                              event.stopPropagation();
                              onCopy(branch.systemBankCode, "大额行号");
                            }}
                          >
                            复制
                          </button>
                        )}
                      </span>
                    </td>
                    <td>
                      <StatusPill
                        value={status}
                        labels={BRANCH_STATUS_LABELS}
                      />
                    </td>
                    <td>
                      <div className="subject-branch-acct-pills">
                        <span className="subject-branch-acct-item">
                          <small>交易</small>
                          <StatusPill
                            value={branch.transactionAccountStatus}
                            labels={BRANCH_STATUS_LABELS}
                          />
                        </span>
                        <span className="subject-branch-acct-item">
                          <small>托管</small>
                          <StatusPill
                            value={branch.custodyAccountStatus}
                            labels={BRANCH_STATUS_LABELS}
                          />
                        </span>
                      </div>
                    </td>
                    <td>
                      <span className="mono">
                        {branchTraders.length > 0
                          ? `${branchTraders.length} 名`
                          : "0"}
                      </span>
                    </td>
                  </tr>
                );
              })}
              {pagedBranches.length === 0 && (
                <tr>
                  <td colSpan="8" className="empty">
                    暂无符合条件的机构参与者
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>

        <PaginationBar
          total={total}
          page={safePage}
          pageSize={pageSize}
          onPageChange={setPage}
          onPageSizeChange={(size) => {
            setPageSize(size);
            setPage(0);
          }}
        >
          <span>共 {total} 条</span>
          <small>
            当前 {rangeStart}-{rangeEnd}
          </small>
        </PaginationBar>
      </div>

      <SideDrawer
        open={Boolean(selectedBranch)}
        title={
          selectedBranch
            ? selectedBranch.fullNameZh ||
              selectedBranch.shortNameZh ||
              selectedBranch.participantCode
            : "机构参与者详情"
        }
        subtitle={
          selectedBranch
            ? `机构参与者 #${selectedBranch.id ?? "-"} · 渠道 ${selectedBranch.businessChannelCode} · 机构号 ${selectedBranch.participantCode}`
            : null
        }
        hint="按 Esc 关闭抽屉；支持查看 MEM.002 完整主数据、下属交易员与承接关系"
        resetKey={selectedBranchKey || null}
        onClose={() => setSelectedBranchKey("")}
      >
        {selectedBranch && (
          <div className="subject-drawer-section-stack">
            <div className="subject-drawer-top-strip">
              <div className="subject-drawer-badges">
                <StatusPill
                  value={resolveBranchStatus(selectedBranch)}
                  labels={BRANCH_STATUS_LABELS}
                />
                {selectedChannel && (
                  <StatusPill
                    value={selectedChannel.channelStatus}
                    labels={CHANNEL_STATUS_LABELS}
                  />
                )}
                <span className="subject-version-tag mono">
                  {selectedBranch.participantCode}
                </span>
              </div>
              <div className="subject-drawer-nav">
                <button
                  type="button"
                  className="ghost subject-nav-step"
                  disabled={selectedIndex <= 0}
                  title="查看上一家机构"
                  onClick={() => stepSelectedBranch(-1)}
                >
                  ↑ 上一家
                </button>
                <button
                  type="button"
                  className="ghost subject-nav-step"
                  disabled={
                    selectedIndex < 0 ||
                    selectedIndex >= filteredBranches.length - 1
                  }
                  title="查看下一家机构"
                  onClick={() => stepSelectedBranch(1)}
                >
                  ↓ 下一家
                </button>
              </div>
            </div>

            <div className="subject-drawer-actions">
              <button
                type="button"
                className="primary"
                onClick={() =>
                  onCopy(selectedBranch.participantCode, "机构参与者代码")
                }
              >
                复制 9 位机构号
              </button>
              <button
                type="button"
                className="ghost"
                onClick={() => onPreviewBranchXml?.(selectedBranch)}
              >
                查看 XML 片段
              </button>
              {selectedBranch.businessChannelCode &&
                selectedBranch.businessChannelCode !== "000000" && (
                  <>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        const code = selectedBranch.businessChannelCode;
                        setSelectedBranchKey("");
                        onOpenChannelDiagnostic?.(code);
                      }}
                    >
                      查看所属渠道 →
                    </button>
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        const code = selectedBranch.businessChannelCode;
                        setSelectedBranchKey("");
                        onShowEnterprisesByChannel?.(code);
                      }}
                    >
                      查看渠道下企业 →
                    </button>
                  </>
                )}
              <button
                type="button"
                className="ghost"
                onClick={() => {
                  const target = selectedBranch;
                  setSelectedBranchKey("");
                  onOpenHistoryForBranch?.(target);
                }}
              >
                变更历史 →
              </button>
            </div>

            <section className="channel-detail-section">
              <h3>基础身份与分类信息</h3>
              <dl className="channel-detail-metadata">
                <div>
                  <dt>所属渠道</dt>
                  <dd>
                    <span className="mono">
                      {selectedBranch.businessChannelCode ?? "-"}
                    </span>
                    {selectedChannel?.channelName
                      ? ` · ${selectedChannel.channelName}`
                      : ""}
                  </dd>
                </div>
                <div>
                  <dt>9 位机构参与者代码</dt>
                  <dd className="mono">{selectedBranch.participantCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>21 位机构业务代码</dt>
                  <dd className="mono">
                    {selectedBranch.participantBusinessCode || "-"}
                  </dd>
                </div>
                <div>
                  <dt>机构中文全称</dt>
                  <dd>{selectedBranch.fullNameZh || "-"}</dd>
                </div>
                <div>
                  <dt>机构中文简称</dt>
                  <dd>{selectedBranch.shortNameZh || "-"}</dd>
                </div>
                <div>
                  <dt>机构英文名称</dt>
                  <dd>
                    {selectedBranch.fullNameEn ||
                      selectedBranch.shortNameEn ||
                      "-"}
                  </dd>
                </div>
                <div>
                  <dt>统一社会信用代码</dt>
                  <dd className="mono">{selectedBranch.socCode || "-"}</dd>
                </div>
                <div>
                  <dt>LEI 编码</dt>
                  <dd className="mono">{selectedBranch.leiCode || "-"}</dd>
                </div>
                <div>
                  <dt>机构类型</dt>
                  <dd>
                    {BRANCH_TYPE_LABELS[selectedBranch.branchType]
                      ? `${BRANCH_TYPE_LABELS[selectedBranch.branchType]}（${selectedBranch.branchType}）`
                      : selectedBranch.branchType || "-"}
                  </dd>
                </div>
                <div>
                  <dt>机构分类</dt>
                  <dd className="mono">{selectedBranch.branchClass || "-"}</dd>
                </div>
                <div>
                  <dt>法人属性</dt>
                  <dd>
                    {CORPORATE_CLASS_LABELS[selectedBranch.corporateClass]
                      ? `${CORPORATE_CLASS_LABELS[selectedBranch.corporateClass]}（${selectedBranch.corporateClass}）`
                      : selectedBranch.corporateClass || "-"}
                  </dd>
                </div>
                <div>
                  <dt>机构层级 / 省份代码</dt>
                  <dd>
                    <span className="mono">
                      {selectedBranch.branchLevel || "-"} /{" "}
                      {selectedBranch.provinceCode || "-"}
                    </span>
                    {PROVINCE_LABELS[selectedBranch.provinceCode]
                      ? `（${PROVINCE_LABELS[selectedBranch.provinceCode]}）`
                      : ""}
                  </dd>
                </div>
                <div>
                  <dt>产品有效期</dt>
                  <dd className="mono">
                    {formatDate(selectedBranch.productBeginDate)} ~{" "}
                    {formatDate(selectedBranch.productEndDate)}
                  </dd>
                </div>
                <div>
                  <dt>最近变更类型</dt>
                  <dd>
                    {BRANCH_CHANGE_TYPE_LABELS[selectedBranch.changeType] ??
                      selectedBranch.changeType ??
                      "-"}
                  </dd>
                </div>
                {selectedBranch.note && (
                  <div className="full-width">
                    <dt>备注</dt>
                    <dd>{selectedBranch.note}</dd>
                  </div>
                )}
              </dl>
            </section>

            <section className="channel-detail-section">
              <h3>账户与行号信息</h3>
              <dl className="channel-detail-metadata">
                <div>
                  <dt>大额支付系统行号</dt>
                  <dd className="mono">
                    {selectedBranch.systemBankCode || "-"}
                  </dd>
                </div>
                <div>
                  <dt>交易账户状态</dt>
                  <dd>
                    <StatusPill
                      value={selectedBranch.transactionAccountStatus}
                      labels={BRANCH_STATUS_LABELS}
                    />
                  </dd>
                </div>
                <div>
                  <dt>托管账户状态</dt>
                  <dd>
                    <StatusPill
                      value={selectedBranch.custodyAccountStatus}
                      labels={BRANCH_STATUS_LABELS}
                    />
                  </dd>
                </div>
                <div>
                  <dt>交易账户号</dt>
                  <dd className="mono">
                    {selectedBranch.transactionAccountId || "-"}
                  </dd>
                </div>
                <div>
                  <dt>托管账户号</dt>
                  <dd className="mono">
                    {selectedBranch.custodyAccountId || "-"}
                  </dd>
                </div>
                <div>
                  <dt>资金账号</dt>
                  <dd className="mono">
                    {selectedBranch.fundAccountNo || "-"}
                  </dd>
                </div>
                <div>
                  <dt>机构开户行号</dt>
                  <dd className="mono">
                    {selectedBranch.branchAccountSvcr || "-"}
                  </dd>
                </div>
                <div>
                  <dt>机构账户户名 / 账号</dt>
                  <dd>
                    {selectedBranch.branchAccountName || "-"}
                    {selectedBranch.branchAccountId ? (
                      <span className="mono">
                        {" "}
                        ({selectedBranch.branchAccountId})
                      </span>
                    ) : null}
                  </dd>
                </div>
                {(selectedBranch.ecdsAcctSvcr || selectedBranch.ecdsAcctId) && (
                  <div>
                    <dt>ECDS 开户行 / 账号</dt>
                    <dd className="mono">
                      {selectedBranch.ecdsAcctSvcr || "-"} /{" "}
                      {selectedBranch.ecdsAcctId || "-"}
                    </dd>
                  </div>
                )}
                {(selectedBranch.nonBankAcctSvcr ||
                  selectedBranch.nonBankWithdrawalAcctId) && (
                  <div>
                    <dt>非银出金账户</dt>
                    <dd>
                      <span className="mono">
                        {selectedBranch.nonBankAcctSvcr || "-"}
                      </span>
                      {" · "}
                      {selectedBranch.nonBankWithdrawalAcctName || "-"}
                      {selectedBranch.nonBankWithdrawalAcctId ? (
                        <span className="mono">
                          {" "}
                          ({selectedBranch.nonBankWithdrawalAcctId})
                        </span>
                      ) : null}
                    </dd>
                  </div>
                )}
              </dl>
            </section>

            <section className="channel-detail-section">
              <h3>联系与管理员信息</h3>
              <dl className="channel-detail-metadata">
                <div>
                  <dt>法定代表人</dt>
                  <dd>{selectedBranch.legalRepresentative || "-"}</dd>
                </div>
                <div>
                  <dt>注册资本</dt>
                  <dd className="mono">
                    {selectedBranch.registeredCapital ?? "-"}
                  </dd>
                </div>
                <div>
                  <dt>联系人</dt>
                  <dd>{selectedBranch.contactName || "-"}</dd>
                </div>
                <div>
                  <dt>联系电话</dt>
                  <dd className="mono">{selectedBranch.contactPhone || "-"}</dd>
                </div>
                <div>
                  <dt>传真</dt>
                  <dd className="mono">{selectedBranch.fax || "-"}</dd>
                </div>
                <div>
                  <dt>电子邮箱</dt>
                  <dd className="mono">{selectedBranch.email || "-"}</dd>
                </div>
                <div>
                  <dt>邮编</dt>
                  <dd className="mono">{selectedBranch.postCode || "-"}</dd>
                </div>
                <div>
                  <dt>地址</dt>
                  <dd>{selectedBranch.address || "-"}</dd>
                </div>
                {(selectedBranch.admin1Id || selectedBranch.admin1Name) && (
                  <div>
                    <dt>管理员 1</dt>
                    <dd>
                      <span className="mono">
                        {selectedBranch.admin1Id || "-"}
                      </span>{" "}
                      {selectedBranch.admin1Name || ""}{" "}
                      {selectedBranch.admin1Status
                        ? `(${TRADER_STATUS_LABELS[selectedBranch.admin1Status] ?? selectedBranch.admin1Status})`
                        : ""}
                    </dd>
                  </div>
                )}
                {(selectedBranch.admin2Id || selectedBranch.admin2Name) && (
                  <div>
                    <dt>管理员 2</dt>
                    <dd>
                      <span className="mono">
                        {selectedBranch.admin2Id || "-"}
                      </span>{" "}
                      {selectedBranch.admin2Name || ""}{" "}
                      {selectedBranch.admin2Status
                        ? `(${TRADER_STATUS_LABELS[selectedBranch.admin2Status] ?? selectedBranch.admin2Status})`
                        : ""}
                    </dd>
                  </div>
                )}
              </dl>
            </section>

            <section className="channel-detail-section">
              <h3>下属交易员（{selectedTraders.length}）</h3>
              {selectedTraders.length === 0 ? (
                <p className="muted">该机构参与者下暂无登记交易员</p>
              ) : (
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>交易员代码</th>
                        <th>姓名</th>
                        <th>类型 / 角色</th>
                        <th>状态</th>
                        <th>联系方式</th>
                      </tr>
                    </thead>
                    <tbody>
                      {selectedTraders.map((trader) => (
                        <tr
                          key={`${trader.participantCode}-${trader.userId}`}
                        >
                          <td className="mono">{trader.userId}</td>
                          <td>{trader.userName || "-"}</td>
                          <td>
                            <div>
                              {USER_TYPE_LABELS[trader.userType]
                                ? `${USER_TYPE_LABELS[trader.userType]}（${trader.userType}）`
                                : trader.userType || "-"}
                            </div>
                            <small className="muted">
                              {USER_ROLE_LABELS[trader.userRole]
                                ? `${USER_ROLE_LABELS[trader.userRole]}（${trader.userRole}）`
                                : trader.userRole || "-"}
                            </small>
                          </td>
                          <td>
                            <StatusPill
                              value={trader.userStatus}
                              labels={TRADER_STATUS_LABELS}
                            />
                          </td>
                          <td>
                            <div className="mono">
                              {trader.mobile || trader.telephone || "-"}
                            </div>
                            {trader.email && (
                              <small className="muted">{trader.email}</small>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </section>

            {selectedRelations.length > 0 && (
              <section className="channel-detail-section">
                <h3>相关机构承接关系（{selectedRelations.length}）</h3>
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>关系类型</th>
                        <th>状态</th>
                        <th>被承接机构</th>
                        <th>承接机构</th>
                        <th>生效日期</th>
                        <th>最近更新</th>
                      </tr>
                    </thead>
                    <tbody>
                      {selectedRelations.map((relation) => (
                        <tr
                          key={`${relation.relation_type}-${relation.original_participant_code}-${relation.current_participant_code}`}
                        >
                          <td>
                            {RELATION_TYPE_LABELS[relation.relation_type] ??
                              relation.relation_type ??
                              "-"}
                          </td>
                          <td>
                            <StatusPill
                              value={relation.relation_status}
                              labels={RELATION_STATUS_LABELS}
                            />
                          </td>
                          <td>
                            <strong className="mono">
                              {relation.original_participant_code}
                            </strong>
                            <small className="subject-table-sub">
                              {branchNameByCode?.get(
                                relation.original_participant_code,
                              ) ?? "未登记机构名称"}
                            </small>
                          </td>
                          <td>
                            <strong className="mono">
                              {relation.current_participant_code}
                            </strong>
                            <small className="subject-table-sub">
                              {branchNameByCode?.get(
                                relation.current_participant_code,
                              ) ?? "未登记机构名称"}
                            </small>
                          </td>
                          <td className="mono">
                            {formatDate(relation.effective_date)}
                          </td>
                          <TimeCell value={relation.updated_at} />
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </section>
            )}
          </div>
        )}
      </SideDrawer>
    </>
  );
}
