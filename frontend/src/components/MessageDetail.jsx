import { useMemo } from "react";
import {
  MESSAGE_LABELS,
  MESSAGE_ORIGIN_DESCRIPTIONS,
  MESSAGE_ORIGIN_LABELS,
  MESSAGE_RESULT_LABELS,
  SEND_LABELS,
  STATUS_LABELS,
} from "../constants/labels";
import { extractMessageAmounts } from "../utils/amounts";
import {
  directionText,
  formatAmount,
  formatTime,
  formatTransportMessageForDisplay,
  messageTypeCode,
} from "../utils/formatters";
import {
  ROUTE_MATCH_FULL_LABELS,
  routeMatchPillClass,
} from "../utils/downlinkRouting";
import { formatSubrange } from "../utils/subrange";
import { TransportHeaderByteMatrix } from "./TransportHeaderByteMatrix";
import { CryptoSignatureStrip } from "./CryptoSignatureXRay";
import { BillPackageLink } from "./BillPackageLink";
import { IdMicroscope } from "./IdMicroscope";
import { OriginalMessageLink } from "./OriginalMessageLink";
import { StatusPill } from "./StatusPill";
import { XmlPreview } from "./XmlPreview";
import "../styles/smartRouting.css";

/**
 * 从原始 XML 中提取最直观的处理/拒绝原因说明，供报文详情顶部异常条前置展示。
 */
function extractRejectionReason(rawXml) {
  const xml = String(rawXml ?? "");
  if (!xml) return "";
  const tags = ["PrcMsg", "RjctRsn", "PrcDesc", "AddtlInf", "DshnrRsn", "Note"];
  for (const tag of tags) {
    const match = new RegExp(`<${tag}>([^<]+)</${tag}>`, "i").exec(xml);
    const text = match?.[1]?.trim();
    if (text) return text;
  }
  return "";
}

const SIGNATURE_RESULT_LABELS = {
  VERIFIED: "验签通过",
  VERIFIED_PKCS7: "验签通过（PKCS#7）",
  SIGNED_SM2: "已签（SM2）",
  SIGNED_PKCS7: "已签（PKCS#7）",
  FAILED: "验签失败",
  SKIPPED_BY_CONFIGURATION: "按配置跳过",
  SKIPPED_ALLOW_UNBOUND: "兼容放行（未绑证跳过）",
  NOT_APPLICABLE: "不适用",
};

/**
 * 报文详情正文：金额摘要、处理结果与元数据、完整传输报文、191 字节报文头（含位段拆解）和原始 XML。
 */
export function MessageDetailBody({
  detail,
  detailOriginalMessageCode,
  loading,
  sendAction,
  copyXml,
  downloadXml,
  onOpenBill,
  onOpenOriginalMessage,
  allowDevActions = false,
}) {
  const formattedFullTransport = useMemo(
    () =>
      formatTransportMessageForDisplay(
        detail?.payload?.rawHeader,
        detail?.payload?.rawXml,
        detail?.rawTransportMessage,
      ),
    [
      detail?.payload?.rawHeader,
      detail?.payload?.rawXml,
      detail?.rawTransportMessage,
    ],
  );
  const downlinkItems = useMemo(() => {
    const currentMsg = detail?.message;
    if (!currentMsg) return [];
    if (Array.isArray(detail?.downlinks) && detail.downlinks.length > 0) {
      return detail.downlinks;
    }
    if (
      currentMsg.direction === "D" &&
      currentMsg.sendStatus &&
      currentMsg.sendStatus !== "NOT_REQUIRED" &&
      (currentMsg.deliveryEndpointUrl ||
        currentMsg.deliveryRouteMatchLabel ||
        currentMsg.deliveryRouteMatchType)
    ) {
      return [
        {
          outboxId: null,
          targetParticipantCode: currentMsg.receiverParticipantCode,
          targetParticipantName: currentMsg.receiverDisplayName,
          sendStatus: currentMsg.sendStatus,
          endpointUrl: currentMsg.deliveryEndpointUrl,
          routeMatchType: currentMsg.deliveryRouteMatchType,
          routeMatchLabel: currentMsg.deliveryRouteMatchLabel,
          attempts: [],
        },
      ];
    }
    return [];
  }, [detail?.downlinks, detail?.message]);

  if (!detail) return null;
  const msg = detail.message;
  const amounts = extractMessageAmounts(detail.payload?.rawXml);
  const fullTransport =
    detail.rawTransportMessage ??
    `${detail.payload?.rawHeader ?? ""}${detail.payload?.rawXml ?? ""}`;
  const resultCode =
    msg.processingResultCode ||
    msg.externalResultCode ||
    (msg.businessResultStatus
      ? MESSAGE_RESULT_LABELS[msg.businessResultStatus] ?? msg.businessResultStatus
      : null);
  const rejectionReason = extractRejectionReason(detail.payload?.rawXml);
  const isFailureResult =
    msg.processingStatus === "FAILED" ||
    msg.processingStatus === "REJECTED" ||
    msg.sendStatus === "FAILED";
  const deliveryInfo = detail.deliveryInfo ?? null;
  const showDownlinkLink =
    msg.direction === "D" &&
    msg.sendStatus !== "NOT_REQUIRED" &&
    (downlinkItems.length > 0 || Boolean(deliveryInfo?.mergedOutboxId));
  const downlinkHash =
    downlinkItems.length === 0 && deliveryInfo?.mergedMessageId
      ? `#downlinks?messageCode=${encodeURIComponent(messageTypeCode(msg.messageCode))}`
      : msg.messageId
        ? `#downlinks?messageId=${encodeURIComponent(msg.messageId)}`
        : msg.businessPackageNo
          ? `#downlinks?packageNo=${encodeURIComponent(msg.businessPackageNo)}`
          : `#downlinks?messageCode=${encodeURIComponent(messageTypeCode(msg.messageCode))}`;

  return (
    <>
      {amounts && (
        <div className="detail-amount-strip" aria-label="报文金额">
          <div className="detail-amount-item primary">
            <span>交易金额</span>
            <strong>
              {amounts.transactionAmount.currency}{" "}
              {formatAmount(amounts.transactionAmount.value)}
            </strong>
          </div>
          {amounts.secondary.map(({ key, label, money }) => (
            <div key={key} className="detail-amount-item secondary">
              <span>{label}</span>
              <strong>
                {money.currency} {formatAmount(money.value)}
              </strong>
            </div>
          ))}
        </div>
      )}

      {(isFailureResult || showDownlinkLink) && (
        <div
          className={`message-result-banner ${
            isFailureResult ? "is-error" : "is-info"
          }`}
        >
          <div>
            <strong>
              {STATUS_LABELS[msg.processingStatus] ?? msg.processingStatus ?? "-"}
              {resultCode ? ` · ${resultCode}` : ""}
            </strong>
            {msg.sendStatus && (
              <span>
                {" "}
                （发送状态：{SEND_LABELS[msg.sendStatus] ?? msg.sendStatus}）
              </span>
            )}
            {isFailureResult && rejectionReason && (
              <div className="message-result-reason">{rejectionReason}</div>
            )}
          </div>
          {showDownlinkLink && (
            <a className="ghost button-link" href={downlinkHash}>
              {["FAILED", "RETRY_WAIT", "PENDING"].includes(msg.sendStatus)
                ? "排查异步下行 →"
                : "查看异步下行 →"}
            </a>
          )}
        </div>
      )}

      {downlinkItems.length > 0 && (
        <section
          className="message-delivery-card"
          aria-label="异步下行投递与路由命中"
        >
          <div className="message-delivery-card-head">
            <strong>
              异步下行投递与路由命中
              {downlinkItems.length > 1
                ? `（全市场广播扇出 · 共 ${downlinkItems.length} 个外部目标）`
                : ""}
            </strong>
          </div>
          <div className="message-delivery-target-list">
            {downlinkItems.map((dl, dlIdx) => {
              const attempts = Array.isArray(dl.attempts) ? dl.attempts : [];
              const routeLabel =
                dl.routeMatchLabel ||
                ROUTE_MATCH_FULL_LABELS[dl.routeMatchType] ||
                (dl.endpointUrl ? "历史路由（未记录级别）" : "未配置回调地址");
              return (
                <div
                  key={dl.outboxId ?? `${dl.targetParticipantCode ?? "dl"}-${dlIdx}`}
                  className="message-delivery-target-item"
                >
                  <div className="message-delivery-target-top">
                    <div className="message-delivery-target-meta">
                      {dl.outboxId != null && (
                        <span className="mono message-delivery-outbox-id">
                          Outbox #{dl.outboxId}
                        </span>
                      )}
                      {dl.targetParticipantCode && (
                        <span className="message-delivery-participant">
                          <span className="mono">{dl.targetParticipantCode}</span>
                          {dl.targetParticipantName &&
                            dl.targetParticipantName !== dl.targetParticipantCode && (
                              <span> {dl.targetParticipantName}</span>
                            )}
                        </span>
                      )}
                      <span
                        className={`sr-pill is-wrap ${routeMatchPillClass(
                          dl.routeMatchType,
                        )}`}
                      >
                        {routeLabel}
                      </span>
                    </div>
                    {dl.sendStatus && (
                      <StatusPill value={dl.sendStatus} labels={SEND_LABELS} />
                    )}
                  </div>
                  <div className="message-delivery-url-row mono">
                    <span className="message-delivery-url-text">
                      {dl.endpointUrl || "未配置回调地址"}
                    </span>
                    {dl.endpointUrl && copyXml && (
                      <button
                        type="button"
                        className="ghost inline-copy-btn"
                        onClick={() => copyXml(dl.endpointUrl, "下行投递地址已复制")}
                      >
                        复制
                      </button>
                    )}
                  </div>
                  {dl.lastErrorMessage && (
                    <div className="message-delivery-error">
                      {dl.lastErrorCode ? `[${dl.lastErrorCode}] ` : ""}
                      {dl.lastErrorMessage}
                    </div>
                  )}
                  {attempts.length > 0 && (
                    <div className="message-delivery-attempts">
                      <div className="message-delivery-attempts-title">
                        投递尝试快照（共 {attempts.length} 次，最新在前）
                      </div>
                      {attempts.map((attempt, aIdx) => {
                        const prevAttempt = attempts[aIdx + 1];
                        const urlChanged =
                          Boolean(attempt.endpointUrl) &&
                          Boolean(prevAttempt?.endpointUrl) &&
                          attempt.endpointUrl !== prevAttempt.endpointUrl;
                        const seqNo = attempts.length - aIdx;
                        return (
                          <div
                            key={attempt.id ?? `${dl.outboxId}-${attempt.attemptNo}-${aIdx}`}
                            className={`message-delivery-attempt-row${
                              attempt.resultStatus !== "SUCCESS" ? " is-err" : ""
                            }`}
                          >
                            <div className="message-delivery-attempt-head">
                              <span className="mono">
                                第 {seqNo} 次
                                {attempt.attemptNo != null && attempt.attemptNo !== seqNo
                                  ? `（本轮 #${attempt.attemptNo}）`
                                  : ""}{" "}
                                · HTTP {attempt.httpStatus ?? "-"} ·{" "}
                                {attempt.durationMs ?? 0} ms
                              </span>
                              <span className="mono">
                                {formatTime(attempt.finishedAt ?? attempt.startedAt)} ·{" "}
                                {SEND_LABELS[attempt.resultStatus] ??
                                  attempt.resultStatus}
                              </span>
                            </div>
                            <div className="message-delivery-attempt-route">
                              {attempt.routeMatchLabel && (
                                <span
                                  className={`sr-pill is-wrap ${routeMatchPillClass(
                                    attempt.routeMatchType,
                                  )}`}
                                >
                                  {attempt.routeMatchLabel}
                                </span>
                              )}
                              <span className="mono message-delivery-attempt-url">
                                {attempt.endpointUrl || "（历史尝试未记录地址快照）"}
                              </span>
                              {urlChanged && (
                                <span className="delivery-url-changed-tag">
                                  较上次地址变更
                                </span>
                              )}
                            </div>
                          </div>
                        );
                      })}
                    </div>
                  )}
                </div>
              );
            })}
          </div>
        </section>
      )}

      {downlinkItems.length === 0 &&
        deliveryInfo?.mode === "DEDUP_MERGED" && (
          <section
            className="message-delivery-card is-merged"
            aria-label="异步下行同址合并去重"
          >
            <div className="message-delivery-card-head">
              <strong>异步下行投递与路由命中（同批次同址合并去重）</strong>
              {deliveryInfo.mergedSendStatus && (
                <StatusPill
                  value={deliveryInfo.mergedSendStatus}
                  labels={SEND_LABELS}
                />
              )}
            </div>
            <div className="message-delivery-target-item">
              <div className="message-delivery-mode-desc">
                该外部渠道与同会话报文
                {deliveryInfo.mergedMessageId
                  ? ` #${deliveryInfo.mergedMessageId}`
                  : ""}
                {deliveryInfo.mergedTargetDisplayName
                  ? `（${deliveryInfo.mergedTargetDisplayName}）`
                  : deliveryInfo.mergedTargetParticipantCode
                    ? `（${deliveryInfo.mergedTargetParticipantCode}）`
                    : ""}
                解析为同一回调地址，已合并由
                {deliveryInfo.mergedOutboxId
                  ? ` Outbox #${deliveryInfo.mergedOutboxId}`
                  : "同会话下行任务"}
                统一推送，未重复建任务。
              </div>
              {deliveryInfo.routeMatchLabel && (
                <div className="message-delivery-target-meta">
                  <span
                    className={`sr-pill is-wrap ${routeMatchPillClass(
                      deliveryInfo.routeMatchType,
                    )}`}
                  >
                    {deliveryInfo.routeMatchLabel}
                  </span>
                </div>
              )}
              <div className="message-delivery-url-row mono">
                <span className="message-delivery-url-text">
                  {deliveryInfo.endpointUrl || "未配置回调地址"}
                </span>
                {deliveryInfo.endpointUrl && copyXml && (
                  <button
                    type="button"
                    className="ghost inline-copy-btn"
                    onClick={() =>
                      copyXml(deliveryInfo.endpointUrl, "合并投递地址已复制")
                    }
                  >
                    复制
                  </button>
                )}
              </div>
            </div>
          </section>
        )}

      {downlinkItems.length === 0 &&
        deliveryInfo?.mode === "SYNC_RESPONSE" && (
          <section
            className="message-delivery-card is-sync"
            aria-label="下行交付方式"
          >
            <div className="message-delivery-card-head">
              <strong>下行交付方式 · 同步 HTTP 响应直返</strong>
              <span className="message-delivery-mode-pill is-sync">
                同步直返
              </span>
            </div>
            <div className="message-delivery-mode-desc">
              本报文已作为上行请求的同步 HTTP 响应体直接返回调用方，无需创建异步 Outbox 回调推送任务。
            </div>
          </section>
        )}

      <dl className="metadata">
        <div>
          <dt>报文号</dt>
          <dd>
            <strong className="message-type-code mono">
              {messageTypeCode(msg.messageCode)}
            </strong>{" "}
            {MESSAGE_LABELS[msg.messageCode] ?? msg.messageCode}{" "}
            <span className="mono">{msg.messageCode}</span>
          </dd>
        </div>
        <div>
          <dt>处理与发送状态</dt>
          <dd className="message-meta-pills">
            <StatusPill value={msg.processingStatus} labels={STATUS_LABELS} />
            {msg.sendStatus && (
              <StatusPill value={msg.sendStatus} labels={SEND_LABELS} />
            )}
            {resultCode && (
              <span className="mono message-meta-code" title="处理/业务结果码">
                {resultCode}
              </span>
            )}
          </dd>
        </div>
        <div>
          <dt>报文来源</dt>
          <dd
            title={
              MESSAGE_ORIGIN_DESCRIPTIONS[msg.messageOrigin] ??
              msg.messageOrigin
            }
          >
            {MESSAGE_ORIGIN_LABELS[msg.messageOrigin] ??
              msg.messageOrigin ??
              "-"}
            {msg.messageOrigin && (
              <span className="mono"> ({msg.messageOrigin})</span>
            )}
          </dd>
        </div>
        <div>
          <dt>逻辑方向</dt>
          <dd>{directionText(msg)}</dd>
        </div>
        <div>
          <dt>消息 ID</dt>
          <dd className="mono detail-copy-row">
            <IdMicroscope kind="msgId" value={msg.messageId} underline>
              <span>{msg.messageId ?? "-"}</span>
            </IdMicroscope>
            {msg.messageId && copyXml && (
              <button
                type="button"
                className="ghost inline-copy-btn"
                onClick={() => copyXml(msg.messageId, "消息 ID 已复制")}
              >
                复制
              </button>
            )}
          </dd>
        </div>
        <div>
          <dt>原报文 / 原消息 ID</dt>
          <dd className="detail-copy-row">
            <span>
              {detailOriginalMessageCode && (
                <strong className="message-type-code mono">
                  {messageTypeCode(detailOriginalMessageCode)}{" "}
                </strong>
              )}
              {msg.originalMessageId ? (
                onOpenOriginalMessage ? (
                  <span className="mono original-message-detail-link">
                    <OriginalMessageLink
                      originalMessageId={msg.originalMessageId}
                      originalMessageCode={detailOriginalMessageCode}
                      rowKey={msg.id ?? null}
                      sourceMessageCode={msg.messageCode ?? null}
                      onOpenOriginalMessage={onOpenOriginalMessage}
                    />
                  </span>
                ) : (
                  <IdMicroscope kind="msgId" value={msg.originalMessageId}>
                    <a
                      className="link-button mono"
                      href={`#messages?messageId=${encodeURIComponent(msg.originalMessageId)}`}
                      title="跳转到该原报文"
                    >
                      {msg.originalMessageId}
                    </a>
                  </IdMicroscope>
                )
              ) : (
                <span className="mono">-</span>
              )}
            </span>
            {msg.originalMessageId && copyXml && (
              <button
                type="button"
                className="ghost inline-copy-btn"
                onClick={() => copyXml(msg.originalMessageId, "原消息 ID 已复制")}
              >
                复制
              </button>
            )}
          </dd>
        </div>
        <div>
          <dt>票据包号</dt>
          <dd className="mono detail-copy-row">
            <span>
              {msg.businessPackageNo && onOpenBill ? (
                <BillPackageLink
                  packageNo={msg.businessPackageNo}
                  subrange={msg.businessSubrange}
                  rowKey={msg.id ?? undefined}
                  onOpenBill={onOpenBill}
                />
              ) : (
                <IdMicroscope
                  kind="packageNo"
                  value={msg.businessPackageNo}
                  subrange={msg.businessSubrange}
                  underline
                >
                  <span>{msg.businessPackageNo ?? "-"}</span>
                </IdMicroscope>
              )}
            </span>
            {msg.businessPackageNo && copyXml && (
              <button
                type="button"
                className="ghost inline-copy-btn"
                onClick={() => copyXml(msg.businessPackageNo, "票据包号已复制")}
              >
                复制
              </button>
            )}
          </dd>
        </div>
        <div>
          <dt>子票区间</dt>
          <dd className="mono">{formatSubrange(msg.businessSubrange) || "-"}</dd>
        </div>
        <div>
          <dt>接收 / 处理时间</dt>
          <dd className="mono">
            {formatTime(msg.receivedAt ?? msg.createdAt)}
            {msg.processedAt ? ` → ${formatTime(msg.processedAt)}` : ""}
          </dd>
        </div>
        {(detail.payload?.signatureResult || detail.payload?.bodyLength != null) && (
          <div>
            <dt>签名与报文体</dt>
            <dd className="detail-copy-row">
              <span>
                {detail.payload?.signatureResult
                  ? `${SIGNATURE_RESULT_LABELS[detail.payload.signatureResult] ?? detail.payload.signatureResult}`
                  : "-"}
                {detail.payload?.bodyLength != null
                  ? ` · ${detail.payload.bodyLength} B`
                  : ""}
                {detail.payload?.bodySha256
                  ? ` · SHA-256 ${detail.payload.bodySha256.slice(0, 12)}…`
                  : ""}
              </span>
              {detail.payload?.bodySha256 && copyXml && (
                <button
                  type="button"
                  className="ghost inline-copy-btn"
                  onClick={() =>
                    copyXml(detail.payload.bodySha256, "报文体 SHA-256 已复制")
                  }
                >
                  复制摘要
                </button>
              )}
            </dd>
          </div>
        )}
      </dl>

      {allowDevActions &&
        msg.messageCode === "NES.012.001" &&
        msg.direction === "U" &&
        !["REJECTED", "FAILED", "CANCELED"].includes(msg.processingStatus) && (
        <div className="operation-group">
          <button
            className="secondary"
            disabled={loading}
            onClick={() =>
              sendAction(
                `/api/dev/recourse-settlement-sample?applicationMessageInstanceId=${msg.id}&partial=false`,
                "追索同意清偿（全额）",
              )
            }
          >
            模拟同意清偿
          </button>
          <button
            className="ghost"
            disabled={loading}
            onClick={() =>
              sendAction(
                `/api/dev/recourse-settlement-sample?applicationMessageInstanceId=${msg.id}&partial=true`,
                "追索同意清偿（部分）",
              )
            }
          >
            模拟部分清偿
          </button>
          <button
            className="ghost danger-action"
            disabled={loading}
            onClick={() =>
              sendAction(
                `/api/dev/recourse-settlement-sample?applicationMessageInstanceId=${msg.id}&partial=false&clearingOutcome=FAILED`,
                "追索同意清偿（DVP失败）",
              )
            }
          >
            模拟 DVP 失败
          </button>
        </div>
      )}

      <div className="detail-section-title">
        <h3>完整传输报文</h3>
        <div className="operation-group">
          <button
            type="button"
            className="ghost"
            disabled={!fullTransport}
            onClick={() => copyXml(fullTransport, "完整传输报文已复制")}
          >
            复制完整传输报文
          </button>
          <button
            type="button"
            className="ghost"
            disabled={!formattedFullTransport}
            title="保留 191 字节报文头，并将 XML 报文体按缩进格式化，方便开发和测试核对"
            onClick={() =>
              copyXml(
                formattedFullTransport,
                "格式化完整报文已复制（含报文头与格式化 XML）",
              )
            }
          >
            复制格式化完整报文
          </button>
        </div>
      </div>
      <p className="transport-meta">
        191 字节报文头 + UTF-8 XML 报文体（格式化复制仅用于人工核对，原始传输报文保持不变）
      </p>
      <pre>{fullTransport || "无报文内容"}</pre>

      <TransportHeaderByteMatrix
        title="191 字节报文头"
        rawHeader={detail.payload?.rawHeader}
        rawXml={detail.payload?.rawXml}
        recordedBodyLength={detail.payload?.bodyLength}
        recordedBodySha256={detail.payload?.bodySha256}
        resetKey={detail?.message?.id}
        copyText={copyXml}
        copySuccessMessage="191 字节报文头已复制"
      />

      <CryptoSignatureStrip
        rawXml={detail.payload?.rawXml}
        messageCode={msg.messageCode}
      />

      <div className="detail-section-title">
        <h3>原始 XML 报文</h3>
        <div className="operation-group">
          <button
            type="button"
            className="ghost"
            disabled={!detail.payload?.rawXml}
            onClick={() => copyXml(detail.payload?.rawXml)}
          >
            复制 XML
          </button>
          <button
            type="button"
            className="ghost"
            disabled={!detail.payload?.rawXml}
            onClick={() =>
              downloadXml(
                detail.payload?.rawXml,
                `${msg.messageCode}-${msg.messageId}.xml`,
              )
            }
          >
            下载 XML
          </button>
        </div>
      </div>
      <p className="transport-meta">
        XML 已格式化展示；复制和下载仍保留后端原始内容
      </p>
      <XmlPreview
        xml={detail.payload?.rawXml}
        className="xml-content"
        emptyText="无报文内容"
      />
    </>
  );
}
