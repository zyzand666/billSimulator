import { useCallback, useEffect, useRef, useState } from "react";
import { BillPackageLink } from "../components/BillPackageLink";
import { SideDrawer } from "../components/SideDrawer";
import { StatusPill } from "../components/StatusPill";
import {
  APPROVAL_ACTION_LABELS,
  DEFAULT_RESPONSE_REPLY_HINTS,
  DEFAULT_RESPONSE_REPLY_HINT_FALLBACK,
  MESSAGE_LABELS,
} from "../constants/labels";
import { formatAmount, formatTime, rowValue } from "../utils/formatters";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import { formatSubrange } from "../utils/subrange";

const DVP_MODE_OPTIONS = [
  {
    value: "SUCCEEDED",
    label: "正常清算成功",
    badge: "CAS.001 成功",
    desc: "DVP 扣款后立即完成清算并结清票据（默认）",
    tone: "ok",
  },
  {
    value: "QUEUED",
    label: "模拟资金排队",
    badge: "CAS.002 排队",
    desc: "先下发资金清算排队通知，可在下方人工释放成功或失败",
    tone: "warn",
  },
  {
    value: "FAILED",
    label: "模拟清算失败",
    badge: "CAS.001 失败",
    desc: "下发清算失败通知并自动恢复票据原状态，测试冲正回滚",
    tone: "danger",
  },
];

const APPROVAL_STATUS_LABELS = {
  PENDING: "待人工",
  SCHEDULED: "等待延迟",
  WAITING_RESPONSE: "无响应",
};

function amountText(value) {
  const text = formatAmount(value);
  return text === "-" ? "-" : `￥${text}`;
}

/**
 * 默认应答策略页：顶部常驻“人工应答待办”条 + 右侧抽屉处理。
 *
 * <p>待办是高频操作队列，原先放在 13 个策略开关之后（约 1100px 以下），
 * 用户不滚动就看不到。现在改为吸顶条常驻展示数量与最新一条，处理动作
 * 收进右侧抽屉，页面宽度不再被挤占，配置区仍是完整三列。
 */
export function ResponsePoliciesPage({
  responsePolicies,
  autoRespond,
  loading,
  onToggle,
  onToggleAutoRespond,
  pendingApprovals,
  approvalLoading,
  onApprovalAction,
  onBatchApproval,
  onOpenBill = null,
  onOpenMessage = null,
}) {
  const [queueOpen, setQueueOpen] = useState(false);
  const [decisionNote, setDecisionNote] = useState("");
  const [dvpOutcome, setDvpOutcome] = useState("SUCCEEDED");
  const [dvpAutoReset, setDvpAutoReset] = useState(false);
  const [queuedClearings, setQueuedClearings] = useState([]);
  const [dvpBusy, setDvpBusy] = useState(false);
  const [dvpFeedback, setDvpFeedback] = useState("");
  const [dvpError, setDvpError] = useState("");
  const dvpRequestIdRef = useRef(0);
  const dvpBusyRef = useRef(false);

  const loadDvpPolicy = useCallback(async ({ manual = false } = {}) => {
    const requestId = ++dvpRequestIdRef.current;
    if (manual) {
      setDvpBusy(true);
      setDvpError("");
    }
    try {
      const response = await fetch("/api/payments/dvp-policy");
      if (requestId !== dvpRequestIdRef.current) return;
      if (!response.ok) {
        if (manual) setDvpError(`刷新 DVP 策略失败（HTTP ${response.status}）`);
        return;
      }
      const body = await response.json();
      if (requestId !== dvpRequestIdRef.current) return;
      setDvpOutcome(body.outcome ?? "SUCCEEDED");
      setDvpAutoReset(Boolean(body.autoResetAfterOne));
      setQueuedClearings(Array.isArray(body.queuedRequests) ? body.queuedRequests : []);
    } catch (error) {
      if (manual && requestId === dvpRequestIdRef.current) {
        setDvpError(error?.message || "刷新 DVP 策略失败");
      }
    } finally {
      if (manual && requestId === dvpRequestIdRef.current) setDvpBusy(false);
    }
  }, []);

  useEffect(() => {
    loadDvpPolicy();
    const handleRefresh = () => loadDvpPolicy();
    window.addEventListener("response-policies-refresh", handleRefresh);
    return () => {
      window.removeEventListener("response-policies-refresh", handleRefresh);
    };
  }, [loadDvpPolicy]);

  const updateDvpPolicy = async (nextOutcome, nextAutoReset) => {
    if (dvpBusyRef.current) return;
    dvpBusyRef.current = true;
    dvpRequestIdRef.current += 1;
    setDvpBusy(true);
    setDvpError("");
    setDvpFeedback("");
    try {
      const response = await fetch("/api/payments/dvp-policy", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          outcome: nextOutcome,
          autoResetAfterOne: nextAutoReset,
        }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "保存 DVP 清算模拟策略失败");
      }
      setDvpOutcome(body.outcome ?? nextOutcome);
      setDvpAutoReset(Boolean(body.autoResetAfterOne));
      setQueuedClearings(Array.isArray(body.queuedRequests) ? body.queuedRequests : []);
      const policyMsg = `DVP 模拟策略已切换为「${
        DVP_MODE_OPTIONS.find((item) => item.value === body.outcome)?.label ??
        body.outcome
      }」${body.autoResetAfterOne ? "（单次触发后自动恢复正常）" : ""}`;
      setDvpFeedback(policyMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: policyMsg, tone: "success" });
    } catch (error) {
      setDvpError(error.message);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: error.message, tone: "error" });
    } finally {
      dvpBusyRef.current = false;
      setDvpBusy(false);
    }
  };

  const completeQueuedClearing = async (clearingId, success) => {
    if (dvpBusyRef.current) return;
    dvpBusyRef.current = true;
    dvpRequestIdRef.current += 1;
    setDvpBusy(true);
    setDvpError("");
    setDvpFeedback("");
    try {
      const response = await fetch(`/api/payments/clearing/${clearingId}/complete`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ success }),
      });
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body.message ?? "释放排队清算失败");
      }
      setQueuedClearings(Array.isArray(body.queuedRequests) ? body.queuedRequests : []);
      const clearingMsg = `清算单 ${body.deliveryOrderNo ?? clearingId} 已释放为「${
        success ? "清算成功" : "清算失败"
      }」${
        body.noticeMessageId
          ? `（${body.noticeMessageCode ?? "CAS.001.002"} 报文 ${body.noticeMessageId}）`
          : ""
      }`;
      setDvpFeedback(clearingMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: clearingMsg, tone: "success" });
    } catch (error) {
      setDvpError(error.message);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: error.message, tone: "error" });
    } finally {
      dvpBusyRef.current = false;
      setDvpBusy(false);
    }
  };
  const acceptedCount = responsePolicies.filter(
    (policy) => policy.autoAccept,
  ).length;
  const policyLabels = Object.fromEntries(
    responsePolicies.map((policy) => [policy.businessType, policy.label]),
  );
  const pendingCount = pendingApprovals.length;
  const latest = pendingApprovals[0] ?? null;
  const latestBusinessType = latest ? rowValue(latest, "business_type") : null;
  const latestMessageCode = latest ? rowValue(latest, "message_code") : null;
  const latestLabel = latest
    ? policyLabels[latestBusinessType] ?? latestBusinessType ?? "-"
    : null;
  const latestAmount = latest ? amountText(rowValue(latest, "amount")) : "-";
  const latestPackageNo = latest ? rowValue(latest, "package_no") : null;

  return (
    <>
      <div className="pending-strip-wrap">
        <div className={`pending-strip${pendingCount > 0 ? "" : " empty"}`}>
          <span className="pending-strip-dot" aria-hidden="true" />
          {pendingCount > 0 ? (
            <>
              <span className="pending-strip-title">
                人工应答待办 <b>{pendingCount}</b> 条
              </span>
              <span className="pending-strip-meta">
                最新：{latestLabel}（{latestMessageCode ?? "-"}）
                {latestAmount !== "-" && ` · ${latestAmount}`}
                {latestPackageNo && ` · 包号 ${latestPackageNo}`}
              </span>
              <button
                type="button"
                className="pending-strip-action"
                onClick={() => setQueueOpen(true)}
              >
                处理 →
              </button>
            </>
          ) : (
            <>
              <span className="pending-strip-title">暂无待人工应答业务</span>
              <span className="pending-strip-meta">
                {autoRespond
                  ? "自动应答开启中，需要签收的业务会按下方默认策略立即处理。"
                  : "自动应答已关闭，新业务会停在这里等待人工处理。"}
              </span>
            </>
          )}
        </div>
      </div>

      <section className="panel response-policy-page">
        <div className="panel-title">
          <div>
            <h2>自动应答总开关</h2>
            <p>
              关闭后，需要对方签收的业务停在待办，不再自动同意或拒绝；
              此时可发送撤销报文测试撤销场景。
            </p>
          </div>
          <span className={`policy-summary ${autoRespond ? "" : "manual"}`}>
            {autoRespond ? "自动应答中" : "人工应答"}
          </span>
        </div>
        <div className={`auto-respond-card ${autoRespond ? "on" : "off"}`}>
          <div className="auto-respond-copy">
            <strong>{autoRespond ? "自动应答已开启" : "自动应答已关闭"}</strong>
            <p>
              {autoRespond
                ? "提示承兑、提示收票、背书、保证、质押、贴现、提示付款等业务会按下方默认策略立即应答。"
                : "新业务会进入顶部人工待办；票据系统可在待签收期间发送 CIM.002 撤销申请。"}
            </p>
          </div>
          <div className="policy-state">
            <span>{autoRespond ? "自动" : "人工"}</span>
            <button
              type="button"
              role="switch"
              aria-checked={autoRespond}
              aria-label="自动应答总开关"
              className={`switch ${autoRespond ? "on" : ""}`}
              disabled={loading}
              onClick={onToggleAutoRespond}
            >
              <span />
            </button>
          </div>
        </div>
      </section>

      <section className="panel response-policy-page">
        <div className="panel-title">
          <div>
            <h2>按业务报文设置默认应答</h2>
            <p>
              自动应答开启时生效；总开关关闭时，这些默认同意/拒绝设置不会生效。
            </p>
          </div>
          <span className={`policy-summary ${autoRespond ? "" : "manual"}`}>
            {autoRespond
              ? `${acceptedCount}/${responsePolicies.length} 默认同意`
              : "自动应答关闭 · 暂不生效"}
          </span>
        </div>
        {!autoRespond && (
          <div className="policy-disabled-hint">
            <strong>自动应答已关闭</strong>
            <span>
              下面按业务报文的默认同意/拒绝开关当前只是预设，不会生效；
              开启顶部总开关后，新业务才会按这些策略自动处理。
            </span>
          </div>
        )}
        <div
          className={`policy-grid response-policy-grid ${
            autoRespond ? "" : "inactive"
          }`}
        >
          {responsePolicies.map((policy) => {
            const replies =
              DEFAULT_RESPONSE_REPLY_HINTS[policy.businessType] ??
              DEFAULT_RESPONSE_REPLY_HINT_FALLBACK;
            const replyHint = policy.autoAccept
              ? replies.accept
              : replies.reject;
            return (
              <article
                className={`policy-card ${
                  policy.autoAccept ? "accepted" : "rejected"
                }`}
                key={policy.businessType}
              >
                <div>
                  <strong>{policy.label}</strong>
                  <small className="mono">{policy.messageCode}</small>
                </div>
                <div className="policy-state">
                  <span>{policy.autoAccept ? "默认同意" : "默认拒绝"}</span>
                  <button
                    type="button"
                    role="switch"
                    aria-checked={policy.autoAccept}
                    aria-label={`${policy.label}默认${
                      policy.autoAccept ? "同意" : "拒绝"
                    }开关`}
                    className={`switch ${policy.autoAccept ? "on" : ""}`}
                    disabled={loading}
                    onClick={() => onToggle(policy)}
                  >
                    <span />
                  </button>
                </div>
                <small
                  className={`policy-reply-hint ${
                    policy.autoAccept ? "accept" : "reject"
                  }`}
                  title={
                    policy.explicitlyConfigured ? "已手动配置" : "使用全局默认"
                  }
                >
                  {replyHint}
                  {!autoRespond && " · 总开关关闭，暂不生效"}
                </small>
              </article>
            );
          })}
        </div>
      </section>

      <section className="panel response-policy-page dvp-sim-panel" data-guide="dvp-clearing-policy">
        <div className="panel-title">
          <div>
            <h2>DVP 资金清算模拟（CAS.001 / CAS.002）</h2>
            <p>
              控制提示付款（NES.011）、主动付款（NES.016）和追索同意清偿（NES.013）进入 DVP 清算时的模拟结果，
              用于测试票据系统资金排队、清算失败回滚与幂等处理。
            </p>
          </div>
          <span
            className={`policy-summary ${
              dvpOutcome === "SUCCEEDED" ? "" : "manual"
            }`}
          >
            {DVP_MODE_OPTIONS.find((item) => item.value === dvpOutcome)?.label ?? dvpOutcome}
            {queuedClearings.length > 0 ? ` · ${queuedClearings.length} 笔排队中` : ""}
          </span>
        </div>

        <div className="dvp-mode-grid" role="radiogroup" aria-label="DVP 清算模拟模式">
          {DVP_MODE_OPTIONS.map((option) => {
            const active = dvpOutcome === option.value;
            return (
              <button
                key={option.value}
                type="button"
                role="radio"
                aria-checked={active}
                disabled={dvpBusy}
                className={`dvp-mode-card is-${option.tone}${active ? " is-active" : ""}`}
                onClick={() => updateDvpPolicy(option.value, dvpAutoReset)}
              >
                <div className="dvp-mode-head">
                  <strong>{option.label}</strong>
                  <span className="dvp-mode-badge mono">{option.badge}</span>
                </div>
                <small>{option.desc}</small>
              </button>
            );
          })}
        </div>

        <div className="dvp-sim-footer">
          <label className="dvp-reset-check">
            <input
              type="checkbox"
              checked={dvpAutoReset}
              disabled={dvpBusy || dvpOutcome === "SUCCEEDED"}
              onChange={(event) => updateDvpPolicy(dvpOutcome, event.target.checked)}
            />
            <span>仅生效一次（仅在模拟失败/排队模式下启用，触发一次后自动复位为正常清算成功）</span>
          </label>
          <button
            type="button"
            className="ghost"
            disabled={dvpBusy}
            onClick={() => loadDvpPolicy({ manual: true })}
          >
            {dvpBusy ? "刷新中…" : "刷新排队列表"}
          </button>
        </div>

        {dvpFeedback && (
          <p className="public-control-notice dvp-feedback" role="status">
            {dvpFeedback}
          </p>
        )}
        {dvpError && (
          <p className="public-control-error dvp-feedback" role="alert">
            {dvpError}
          </p>
        )}

        {queuedClearings.length > 0 && (
          <div className="dvp-queued-box">
            <div className="dvp-queued-head">
              <strong>当前排队中的 DVP 清算请求（{queuedClearings.length} 笔）</strong>
              <small>点击下方动作模拟人行资金补足成功或扣款失败，实时下发 CAS.001.002</small>
            </div>
            <div className="dvp-queued-list">
              {queuedClearings.map((item) => (
                <div className="dvp-queued-row" key={item.id}>
                  <div className="dvp-queued-info">
                    <div className="dvp-queued-title">
                      <span className="ccm-action-code">{item.deliveryOrderNo}</span>
                      {item.packageNo && onOpenBill ? (
                        <BillPackageLink
                          packageNo={item.packageNo}
                          subrange={item.subrange}
                          onOpenBill={onOpenBill}
                        />
                      ) : (
                        <strong className="mono">{item.packageNo}</strong>
                      )}
                      <span className="dvp-queued-amt">
                        {amountText(item.settlementAmount)}
                      </span>
                    </div>
                    <small className="mono">
                      付款方 {item.debtorParticipantCode} → 收款方 {item.creditorParticipantCode}
                      {item.subrange ? ` · 区间 ${formatSubrange(item.subrange)}` : ""}
                    </small>
                  </div>
                  <div className="dvp-queued-actions">
                    <button
                      type="button"
                      className="primary"
                      disabled={dvpBusy}
                      onClick={() => completeQueuedClearing(item.id, true)}
                    >
                      释放成功（CAS.001）
                    </button>
                    <button
                      type="button"
                      className="ghost downlink-cancel-failed-btn"
                      disabled={dvpBusy}
                      onClick={() => completeQueuedClearing(item.id, false)}
                    >
                      释放失败（CAS.001）
                    </button>
                  </div>
                </div>
              ))}
            </div>
          </div>
        )}
      </section>

      <SideDrawer
        open={queueOpen}
        title="人工应答待办"
        subtitle={
          pendingCount > 0
            ? `${pendingCount} 条待处理 · 处理完成后列表自动刷新`
            : "当前没有待处理业务"
        }
        hint={
          autoRespond
            ? "自动应答开启中；关闭总开关后，新业务会停在这里等待人工处理。"
            : "撤销请由票据系统发送 CIM.002 报文。"
        }
        onClose={() => setQueueOpen(false)}
      >
        {pendingCount > 0 ? (
          <div className="drawer-task-list">
            <div className="approval-drawer-toolbar">
              <input
                type="text"
                maxLength={150}
                value={decisionNote}
                placeholder="可选：自定义签收/拒绝备注（最多 150 字，留空使用默认说明）"
                aria-label="签收或拒绝备注"
                onChange={(event) => setDecisionNote(event.target.value)}
              />
              {onBatchApproval && pendingCount > 1 && (
                <div className="operation-group compact-actions">
                  <button
                    type="button"
                    disabled={loading || approvalLoading}
                    onClick={() => {
                      onBatchApproval(true, decisionNote);
                      setDecisionNote("");
                    }}
                  >
                    全部同意（{pendingCount}）
                  </button>
                  <button
                    type="button"
                    className="ghost danger-action"
                    disabled={loading || approvalLoading}
                    onClick={() => {
                      onBatchApproval(false, decisionNote);
                      setDecisionNote("");
                    }}
                  >
                    全部拒绝
                  </button>
                </div>
              )}
            </div>
            {pendingApprovals.map((approval) => {
              const taskId = rowValue(approval, "task_id");
              const messageCode = rowValue(approval, "message_code");
              const businessType = rowValue(approval, "business_type");
              const taskAction = rowValue(approval, "task_action");
              const packageNo = rowValue(approval, "package_no");
              const appMessageId = rowValue(approval, "application_message_id");
              const appMessageBusinessId = rowValue(
                approval,
                "application_message_business_id",
              );
              const counterpartyCode = rowValue(
                approval,
                "counterparty_participant_code",
              );
              const executeAt = rowValue(approval, "task_execute_at");
              return (
                <article className="drawer-task" key={taskId}>
                  <header className="drawer-task-head">
                    <div className="drawer-task-title">
                      <strong>
                        {MESSAGE_LABELS[messageCode] ?? messageCode}
                      </strong>
                      <small className="mono">{messageCode}</small>
                    </div>
                    <span className="drawer-task-amount">
                      {amountText(rowValue(approval, "amount"))}
                    </span>
                  </header>
                  <div className="drawer-task-meta">
                    <span>
                      {policyLabels[businessType] ?? businessType} ·{" "}
                      {APPROVAL_ACTION_LABELS[taskAction] ?? taskAction}
                    </span>
                    <span className="mono">
                      {packageNo ? (
                        onOpenBill ? (
                          <BillPackageLink
                            packageNo={packageNo}
                            subrange={rowValue(approval, "subrange")}
                            onOpenBill={(target) => {
                              setQueueOpen(false);
                              onOpenBill(target);
                            }}
                          />
                        ) : (
                          <a
                            className="link-button mono"
                            href={`#bills?packageNo=${encodeURIComponent(packageNo)}`}
                            onClick={() => setQueueOpen(false)}
                          >
                            包号 {packageNo}
                          </a>
                        )
                      ) : (
                        "包号 -"
                      )}
                    </span>
                    <span className="mono">
                      {formatSubrange(rowValue(approval, "subrange")) || "-"}
                    </span>
                    <StatusPill
                      value={rowValue(approval, "task_action_status")}
                      labels={APPROVAL_STATUS_LABELS}
                    />
                  </div>
                  {(counterpartyCode || appMessageBusinessId || executeAt) && (
                    <div className="drawer-task-meta">
                      {counterpartyCode && (
                        <span className="mono">对手方 {counterpartyCode}</span>
                      )}
                      {appMessageBusinessId && (
                        <span className="mono" title={appMessageBusinessId}>
                          消息 {String(appMessageBusinessId).slice(0, 6)}…
                          {String(appMessageBusinessId).slice(-8)}
                        </span>
                      )}
                      {executeAt && (
                        <span className="mono">
                          计划 {formatTime(executeAt)}
                        </span>
                      )}
                    </div>
                  )}
                  <div className="pending-actions">
                    <button
                      type="button"
                      disabled={loading || approvalLoading}
                      onClick={() => {
                        onApprovalAction(taskId, "decision", true, decisionNote);
                        setDecisionNote("");
                      }}
                    >
                      同意
                    </button>
                    <button
                      type="button"
                      className="secondary"
                      disabled={loading || approvalLoading}
                      onClick={() => {
                        onApprovalAction(taskId, "decision", false, decisionNote);
                        setDecisionNote("");
                      }}
                    >
                      拒绝
                    </button>
                    {appMessageId && onOpenMessage ? (
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => {
                          setQueueOpen(false);
                          onOpenMessage(appMessageId);
                        }}
                      >
                        看原报文 →
                      </button>
                    ) : appMessageBusinessId ? (
                      <a
                        className="ghost button-link"
                        href={`#messages?messageId=${encodeURIComponent(appMessageBusinessId)}`}
                        onClick={() => setQueueOpen(false)}
                      >
                        看原报文 →
                      </a>
                    ) : packageNo ? (
                      <a
                        className="ghost button-link"
                        href={`#messages?packageNo=${encodeURIComponent(packageNo)}`}
                        onClick={() => setQueueOpen(false)}
                      >
                        看原报文 →
                      </a>
                    ) : null}
                  </div>
                </article>
              );
            })}
          </div>
        ) : (
          <p className="empty">
            当前没有待处理业务
            {autoRespond ? "；自动应答开启时新业务会被立即处理。" : "。"}
          </p>
        )}
      </SideDrawer>
    </>
  );
}
