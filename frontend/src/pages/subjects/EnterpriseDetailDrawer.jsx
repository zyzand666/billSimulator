import { useEffect, useMemo, useState } from "react";
import { SideDrawer } from "../../components/SideDrawer";
import { StatusPill } from "../../components/StatusPill";
import { formatTime } from "../../utils/formatters";
import { describeMasterDataEvent } from "../../utils/masterDataChanges";
import {
  ACCOUNT_STATUS_LABELS,
  ACTIVE_MGMT_STATUS_LABELS,
  ACTIVE_MGMT_TYPE_LABELS,
  CHANNEL_STATUS_LABELS,
  CUSTOMER_SCALE_LABELS,
  CUSTOMER_TYPE_LABELS,
  ENTERPRISE_STATUS_LABELS,
  evaluateEnterpriseReadiness,
  formatDate,
  formatFlag,
  isChannelInactive,
  SUPPLEMENT_STATUS_LABELS,
} from "./subjectLabels";

export function EnterpriseDetailDrawer({
  open,
  enterpriseDetail,
  loading,
  actionLoading,
  channelByCode,
  readiness,
  enterprises,
  sessionBusy,
  sessionError = "",
  sessionNotice = "",
  onStepEnterprise,
  onClose,
  onCopy,
  onPreviewXml,
  onOpenHistoryFor,
  onOpenMessage,
  onLoginChannel,
  onDeleteEnterprise,
}) {
  const [subTab, setSubTab] = useState("overview");
  const enterprise = enterpriseDetail?.enterprise ?? null;

  useEffect(() => {
    setSubTab("overview");
  }, [enterprise?.id]);

  const ticketAccounts = enterpriseDetail?.ticketAccounts ?? [];
  const settlementAccounts = enterpriseDetail?.settlementAccounts ?? [];
  const attachments = enterpriseDetail?.attachments ?? [];
  const supplements = enterpriseDetail?.supplements ?? [];
  const activeManagementAccounts =
    enterpriseDetail?.activeManagementAccounts ?? [];
  const events = enterpriseDetail?.events ?? [];

  const channel = enterprise
    ? channelByCode.get(enterprise.businessChannelCode)
    : null;
  const channelReadiness = enterprise
    ? readiness?.channels?.[enterprise.businessChannelCode] ?? null
    : null;

  const check = useMemo(
    () =>
      evaluateEnterpriseReadiness({
        enterprise,
        channel,
        channelReadiness,
        gates: readiness?.gates ?? {},
        ticketAccounts,
        settlementAccounts,
      }),
    [
      channel,
      channelReadiness,
      enterprise,
      readiness?.gates,
      settlementAccounts,
      ticketAccounts,
    ],
  );

  const currentIndex = enterprise
    ? enterprises.findIndex((item) => item.id === enterprise.id)
    : -1;
  const hasPrev = currentIndex > 0;
  const hasNext = currentIndex >= 0 && currentIndex < enterprises.length - 1;
  const extraCount =
    attachments.length + supplements.length + activeManagementAccounts.length;

  const canQuickLogin =
    enterprise &&
    !isChannelInactive(channel?.channelStatus) &&
    (check.blockers.some((item) => item.action === "login") ||
      check.warnings.some((item) => item.action === "login"));

  return (
    <SideDrawer
      open={open}
      title={enterprise ? enterprise.customerName : "企业报备详情"}
      subtitle={
        enterprise
          ? `企业报备 #${enterprise.id} · 渠道 ${enterprise.businessChannelCode} · 识别码 ${enterprise.subjectIdentifier}`
          : "正在加载企业报备详情…"
      }
      hint="按 Esc 关闭抽屉；支持一键复制编码/XML 片段与四段式快速浏览"
      resetKey={enterprise?.id ?? null}
      onClose={onClose}
    >
      {!enterprise && loading && (
        <p className="empty">正在加载企业报备详情…</p>
      )}

      {enterprise && (
        <div
          key={enterprise.id}
          className={`subject-drawer-content${loading ? " is-loading" : ""}`}
        >
          {/* Status + Prev/Next Bar */}
          <div className="subject-drawer-top-strip">
            <div className="subject-drawer-badges">
              <StatusPill
                value={enterprise.customerStatus}
                labels={ENTERPRISE_STATUS_LABELS}
              />
              {channel && (
                <StatusPill
                  value={channel.channelStatus}
                  labels={CHANNEL_STATUS_LABELS}
                />
              )}
              <span className="subject-version-tag mono">
                v{enterprise.versionNo ?? 0}
              </span>
              {loading && (
                <span className="subject-detail-syncing">同步中…</span>
              )}
            </div>
            <div className="subject-drawer-nav">
              <button
                type="button"
                className="ghost subject-nav-step"
                disabled={!hasPrev}
                title="查看上一家企业"
                onClick={() => onStepEnterprise(-1)}
              >
                ↑ 上一家
              </button>
              <button
                type="button"
                className="ghost subject-nav-step"
                disabled={!hasNext}
                title="查看下一家企业"
                onClick={() => onStepEnterprise(1)}
              >
                ↓ 下一家
              </button>
            </div>
          </div>

          {/* Live Eligibility Pre-flight Banner */}
          <section
            className={`subject-readiness-banner is-${check.level}`}
            aria-label="联调准入体检"
          >
            {check.level === "ok" ? (
              <div className="subject-readiness-head">
                <strong>
                  ✓ 联调准入体检通过：可直接作为出票人 / 收款人 / 背书方发起业务
                </strong>
              </div>
            ) : (
              <>
                <div className="subject-readiness-head">
                  <strong>
                    {check.blockers.length > 0
                      ? `✕ 存在 ${check.blockers.length} 项门禁阻断${
                          check.warnings.length > 0
                            ? ` · ${check.warnings.length} 项联调提醒`
                            : ""
                        }`
                      : `▲ ${check.warnings.length} 项联调提醒（当前未触发门禁阻断）`}
                  </strong>
                  <div className="subject-readiness-quick">
                    {canQuickLogin && (
                      <button
                        type="button"
                        className="subject-inline-action"
                        disabled={Boolean(sessionBusy)}
                        onClick={() =>
                          onLoginChannel(enterprise.businessChannelCode)
                        }
                      >
                        {sessionBusy ===
                        `${enterprise.businessChannelCode}-login`
                          ? "登录中…"
                          : `一键登录渠道 ${enterprise.businessChannelCode}`}
                      </button>
                    )}
                    {check.blockers
                      .concat(check.warnings)
                      .some((i) => i.action === "cert") && (
                      <a
                        className="subject-inline-action"
                        href={`#public-control?channel=${encodeURIComponent(
                          enterprise.businessChannelCode,
                        )}`}
                      >
                        去绑 CCM013 证书 →
                      </a>
                    )}
                    {check.blockers
                      .concat(check.warnings)
                      .some((i) => i.action === "pkm") && (
                      <a
                        className="subject-inline-action"
                        href={`#security?channel=${encodeURIComponent(
                          enterprise.businessChannelCode,
                        )}`}
                      >
                        去登记 PKM 公钥 →
                      </a>
                    )}
                  </div>
                </div>
                {sessionError && (
                  <p className="public-control-error subject-drawer-session-feedback" role="alert">
                    {sessionError}
                  </p>
                )}
                {!sessionError && sessionNotice && (
                  <p className="public-control-notice subject-drawer-session-feedback" role="status">
                    {sessionNotice}
                  </p>
                )}
                <ul className="subject-readiness-list">
                  {check.blockers.map((item) => (
                    <li key={item.key} className="is-blocker">
                      {item.text}
                    </li>
                  ))}
                  {check.warnings.map((item) => (
                    <li key={item.key}>{item.text}</li>
                  ))}
                </ul>
              </>
            )}
          </section>

          {/* Developer / Tester Action Toolbar */}
          <div className="subject-drawer-actions">
            <button
              type="button"
              className="primary subject-xml-trigger"
              onClick={() =>
                onPreviewXml(enterprise, ticketAccounts, settlementAccounts)
              }
            >
              复制 XML 参与者片段
            </button>
            <a className="ghost button-link" href="#business-initiation">
              去业务发起 →
            </a>
            <a className="ghost button-link" href="#bills">
              票据查询 →
            </a>
            <a
              className="ghost button-link"
              href={`#trade-info?company=${encodeURIComponent(
                enterprise.customerName,
              )}`}
            >
              贸易信息 →
            </a>
            <button
              type="button"
              className="ghost"
              onClick={() => {
                onClose();
                onOpenHistoryFor(enterprise);
              }}
            >
              全部变更
            </button>
            <button
              type="button"
              className="ghost danger-action"
              disabled={actionLoading}
              onClick={() =>
                onDeleteEnterprise(enterprise, {
                  ticketCount: ticketAccounts.length,
                  settlementCount: settlementAccounts.length,
                })
              }
            >
              删除报备
            </button>
          </div>

          {/* 4 Segmented Sub-tabs */}
          <div
            className="subject-drawer-subtabs"
            role="tablist"
            aria-label="企业报备详情分区"
          >
            <button
              type="button"
              role="tab"
              aria-selected={subTab === "overview"}
              className={subTab === "overview" ? "active" : ""}
              onClick={() => setSubTab("overview")}
            >
              概览与账户
              <span className="subject-subtab-count">
                {ticketAccounts.length + settlementAccounts.length}
              </span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={subTab === "profile"}
              className={subTab === "profile" ? "active" : ""}
              onClick={() => setSubTab("profile")}
            >
              工商与法人
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={subTab === "extra"}
              className={subTab === "extra" ? "active" : ""}
              onClick={() => setSubTab("extra")}
            >
              附加与 PAM
              <span className="subject-subtab-count">{extraCount}</span>
            </button>
            <button
              type="button"
              role="tab"
              aria-selected={subTab === "events"}
              className={subTab === "events" ? "active" : ""}
              onClick={() => setSubTab("events")}
            >
              变更轨迹
              <span className="subject-subtab-count">{events.length}</span>
            </button>
          </div>

          {/* Sub-tab 1: Overview & Accounts */}
          {subTab === "overview" && (
            <div className="subject-drawer-section-stack">
              <div className="detail-section-title">
                <h3>核心报备标识</h3>
                <span className="muted">来源 MEM.007.001</span>
              </div>
              <dl className="metadata subject-detail-metadata">
                <div>
                  <dt>所属渠道</dt>
                  <dd>
                    <span className="subject-copy-line">
                      <strong className="mono">
                        {enterprise.businessChannelCode}
                      </strong>
                      <button
                        type="button"
                        className="subject-copy-btn"
                        onClick={() =>
                          onCopy(enterprise.businessChannelCode, "渠道代码")
                        }
                      >
                        复制
                      </button>
                    </span>
                    <small>{channel?.channelName ?? "未登记渠道名称"}</small>
                  </dd>
                </div>
                <div>
                  <dt>报备日期</dt>
                  <dd className="mono">
                    {formatDate(enterprise.reportedDate)}
                  </dd>
                </div>
                <div className="subject-metadata-wide">
                  <dt>统一社会信用代码</dt>
                  <dd className="subject-copy-line">
                    <span className="mono">{enterprise.socCode}</span>
                    <button
                      type="button"
                      className="subject-copy-btn"
                      onClick={() =>
                        onCopy(enterprise.socCode, "统一社会信用代码")
                      }
                    >
                      复制
                    </button>
                  </dd>
                </div>
                <div className="subject-metadata-wide">
                  <dt>业务主体识别码</dt>
                  <dd className="subject-copy-line">
                    <span className="mono">{enterprise.subjectIdentifier}</span>
                    <button
                      type="button"
                      className="subject-copy-btn"
                      onClick={() =>
                        onCopy(enterprise.subjectIdentifier, "业务主体识别码")
                      }
                    >
                      复制
                    </button>
                  </dd>
                </div>
                <div>
                  <dt>主数据版本</dt>
                  <dd className="mono">v{enterprise.versionNo ?? 0}</dd>
                </div>
                <div>
                  <dt>最近更新</dt>
                  <dd className="mono">{formatTime(enterprise.updatedAt)}</dd>
                </div>
              </dl>

              <div className="detail-section-title">
                <h3>票据账户</h3>
                <span className="muted">共 {ticketAccounts.length} 个</span>
              </div>
              {ticketAccounts.length === 0 ? (
                <p className="muted">暂无票据账户</p>
              ) : (
                <div className="subject-account-list">
                  {ticketAccounts.map((account) => (
                    <article className="subject-account-card" key={account.id}>
                      <div className="subject-account-head">
                        <span className="subject-copy-line">
                          <strong className="mono">{account.accountNo}</strong>
                          <button
                            type="button"
                            className="subject-copy-btn"
                            onClick={() =>
                              onCopy(account.accountNo, "票据账号")
                            }
                          >
                            复制
                          </button>
                        </span>
                        <StatusPill
                          value={account.accountStatus}
                          labels={ACCOUNT_STATUS_LABELS}
                        />
                      </div>
                      <small>
                        有效期 {formatDate(account.effectiveFrom)} ~{" "}
                        {formatDate(account.effectiveTo)}
                      </small>
                    </article>
                  ))}
                </div>
              )}

              <div className="detail-section-title">
                <h3>结算账户</h3>
                <span className="muted">共 {settlementAccounts.length} 个</span>
              </div>
              {settlementAccounts.length === 0 ? (
                <p className="muted">暂无结算账户</p>
              ) : (
                <div className="subject-account-list">
                  {settlementAccounts.map((account) => (
                    <article className="subject-account-card" key={account.id}>
                      <div className="subject-account-head">
                        <span className="subject-copy-line">
                          <strong className="mono">{account.accountNo}</strong>
                          <button
                            type="button"
                            className="subject-copy-btn"
                            onClick={() =>
                              onCopy(account.accountNo, "结算账号")
                            }
                          >
                            复制
                          </button>
                        </span>
                        <StatusPill
                          value={account.accountStatus}
                          labels={ACCOUNT_STATUS_LABELS}
                        />
                      </div>
                      <small>
                        {account.accountName ?? "未登记账户名称"} · 开户行{" "}
                        <span className="mono">
                          {account.openBankId ?? "-"}
                        </span>
                        {account.openBankId && (
                          <>
                            {" "}
                            <button
                              type="button"
                              className="subject-copy-btn"
                              onClick={() =>
                                onCopy(account.openBankId, "开户行号")
                              }
                            >
                              复制行号
                            </button>
                          </>
                        )}
                      </small>
                    </article>
                  ))}
                </div>
              )}
            </div>
          )}

          {/* Sub-tab 2: Corporate Profile & Legal Rep */}
          {subTab === "profile" && (
            <div className="subject-drawer-section-stack">
              <div className="detail-section-title">
                <h3>企业基本信息</h3>
              </div>
              <dl className="metadata subject-detail-metadata">
                <div>
                  <dt>企业规模</dt>
                  <dd title={enterprise.customerScale ?? ""}>
                    {CUSTOMER_SCALE_LABELS[enterprise.customerScale] ??
                      enterprise.customerScale ??
                      "-"}
                  </dd>
                </div>
                <div>
                  <dt>行业代码</dt>
                  <dd>{enterprise.industryCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>企业类型</dt>
                  <dd title={enterprise.customerType ?? ""}>
                    {CUSTOMER_TYPE_LABELS[enterprise.customerType] ??
                      enterprise.customerType ??
                      "-"}
                  </dd>
                </div>
                <div>
                  <dt>信用评级</dt>
                  <dd>{enterprise.creditRating ?? "-"}</dd>
                </div>
                <div>
                  <dt>评级主体</dt>
                  <dd>{enterprise.ratingSubject ?? "-"}</dd>
                </div>
                <div>
                  <dt>评级到期日</dt>
                  <dd className="mono">
                    {formatDate(enterprise.ratingDueDate)}
                  </dd>
                </div>
              </dl>

              <div className="detail-section-title">
                <h3>法人信息</h3>
              </div>
              <dl className="metadata subject-detail-metadata">
                <div>
                  <dt>法人姓名</dt>
                  <dd>{enterprise.legalRepresentativeName ?? "-"}</dd>
                </div>
                <div>
                  <dt>证件类型</dt>
                  <dd>{enterprise.legalRepresentativeDocType ?? "-"}</dd>
                </div>
                <div className="subject-metadata-wide">
                  <dt>证件号码</dt>
                  <dd className="mono">
                    {enterprise.legalRepresentativeDocNo ?? "-"}
                  </dd>
                </div>
              </dl>

              <div className="detail-section-title">
                <h3>联系与地址</h3>
              </div>
              <dl className="metadata subject-detail-metadata">
                <div className="subject-metadata-wide">
                  <dt>电子邮箱</dt>
                  <dd>{enterprise.email ?? "-"}</dd>
                </div>
                <div className="subject-metadata-wide">
                  <dt>注册地址</dt>
                  <dd>{enterprise.registeredAddress ?? "-"}</dd>
                </div>
                <div className="subject-metadata-wide">
                  <dt>经营地址</dt>
                  <dd>{enterprise.businessAddress ?? "-"}</dd>
                </div>
              </dl>

              <div className="detail-section-title">
                <h3>标识与标签</h3>
              </div>
              <dl className="metadata subject-detail-metadata">
                <div>
                  <dt>LCC 编码</dt>
                  <dd className="mono">{enterprise.lccCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>LEI 编码</dt>
                  <dd className="mono">{enterprise.leiCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>农业标识</dt>
                  <dd>{formatFlag(enterprise.agricultureFlag)}</dd>
                </div>
                <div>
                  <dt>绿色标识</dt>
                  <dd>{formatFlag(enterprise.greenFlag)}</dd>
                </div>
                <div>
                  <dt>科技标识</dt>
                  <dd>{formatFlag(enterprise.technologyFlag)}</dd>
                </div>
              </dl>
            </div>
          )}

          {/* Sub-tab 3: Attachments, Supplements, PAM */}
          {subTab === "extra" && (
            <div className="subject-drawer-section-stack">
              <div
                className="detail-section-title"
                data-guide="subject-active-management"
              >
                <h3>主动管理账户（PAM）</h3>
                <span className="muted">
                  共 {activeManagementAccounts.length} 个
                </span>
              </div>
              {activeManagementAccounts.length === 0 ? (
                <p className="muted">暂无主动管理账户</p>
              ) : (
                <div className="subject-account-list">
                  {activeManagementAccounts.map((acct) => (
                    <article className="subject-account-card" key={acct.id}>
                      <div className="subject-account-head">
                        <span className="subject-copy-line">
                          <strong className="mono">{acct.accountNo}</strong>
                          <button
                            type="button"
                            className="subject-copy-btn"
                            onClick={() => onCopy(acct.accountNo, "PAM 账号")}
                          >
                            复制
                          </button>
                        </span>
                        <StatusPill
                          value={acct.accountStatus}
                          labels={ACTIVE_MGMT_STATUS_LABELS}
                        />
                      </div>
                      <small>
                        {acct.accountName ?? "未登记户名"} ·{" "}
                        {ACTIVE_MGMT_TYPE_LABELS[acct.managementAccountType] ??
                          acct.managementAccountType ??
                          "-"}{" "}
                        · 开户行 {acct.openBankId ?? "-"}
                      </small>
                      <small>
                        渠道 {acct.businessChannelCode ?? "-"} · 权限{" "}
                        {acct.grantPermissions || "-"}
                      </small>
                    </article>
                  ))}
                </div>
              )}

              <div className="detail-section-title">
                <h3>补充信息 / 有限追索</h3>
                <span className="muted">共 {supplements.length} 项</span>
              </div>
              {supplements.length === 0 ? (
                <p className="muted">暂无补充信息登记</p>
              ) : (
                <div className="subject-account-list">
                  {supplements.map((item) => (
                    <article className="subject-account-card" key={item.id}>
                      <div className="subject-account-head">
                        <strong className="mono">{item.itemCode ?? "-"}</strong>
                        <StatusPill
                          value={item.itemStatus}
                          labels={SUPPLEMENT_STATUS_LABELS}
                        />
                      </div>
                      <small>
                        签约渠道 {item.signedChannelCode ?? "-"} · 主办渠道{" "}
                        {item.sponsorChannelCode ?? "-"} · 白名单{" "}
                        {formatFlag(item.whitelistFlag)}
                        {item.whitelistEffectiveDate
                          ? `（生效 ${formatDate(item.whitelistEffectiveDate)}）`
                          : ""}
                      </small>
                      {(item.effectiveFrom ||
                        item.effectiveTo ||
                        item.itemContent) && (
                        <small>
                          {item.effectiveFrom || item.effectiveTo
                            ? `有效期 ${formatDate(
                                item.effectiveFrom,
                              )} ~ ${formatDate(item.effectiveTo)}`
                            : ""}
                          {item.itemContent ? ` · ${item.itemContent}` : ""}
                        </small>
                      )}
                    </article>
                  ))}
                </div>
              )}

              <div className="detail-section-title">
                <h3>附件信息</h3>
                <span className="muted">共 {attachments.length} 项</span>
              </div>
              {attachments.length === 0 ? (
                <p className="muted">暂无附件登记</p>
              ) : (
                <div className="subject-account-list">
                  {attachments.map((att, index) => (
                    <article
                      className="subject-account-card"
                      key={`${att.attType ?? "att"}-${
                        att.attBatchNo ?? index
                      }`}
                    >
                      <div className="subject-account-head">
                        <strong className="mono">
                          {att.attType ?? "-"} · {att.attBatchNo ?? "-"}
                        </strong>
                        <StatusPill
                          value={att.attachmentStatus}
                          labels={ACCOUNT_STATUS_LABELS}
                        />
                      </div>
                      <small>登记日期 {formatDate(att.registrationDate)}</small>
                    </article>
                  ))}
                </div>
              )}
            </div>
          )}

          {/* Sub-tab 4: Recent Change Trail */}
          {subTab === "events" && (
            <div className="subject-drawer-section-stack">
              <div className="detail-section-title">
                <h3>最近变更</h3>
                <button
                  type="button"
                  className="link-button"
                  onClick={() => {
                    onClose();
                    onOpenHistoryFor(enterprise);
                  }}
                >
                  去变更历史看完整 Diff →
                </button>
              </div>
              {events.length === 0 ? (
                <p className="muted">暂无变更记录</p>
              ) : (
                <div className="subject-mini-event-list">
                  {events.map((event) => {
                    const info = describeMasterDataEvent(event);
                    return (
                      <div className="subject-mini-event" key={event.id}>
                        <span className={`event-action ${info.tone}`}>
                          {info.actionLabel}
                        </span>
                        <strong>{info.entityLabel}</strong>
                        <span className="mono">{event.messageCode}</span>
                        {event.messageInstanceId && onOpenMessage && (
                          <button
                            type="button"
                            className="link-button"
                            onClick={() => {
                              onClose();
                              onOpenMessage(event.messageInstanceId);
                            }}
                          >
                            查看报文
                          </button>
                        )}
                        <span className="subject-mini-event-time">
                          {formatTime(event.createdAt)}
                        </span>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </SideDrawer>
  );
}
