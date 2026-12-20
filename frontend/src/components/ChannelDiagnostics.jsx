import { useCallback, useEffect, useState } from "react";
import { copyTextSafe } from "../utils/clipboard";
import { formatTime } from "../utils/formatters";
import { MessageDetailDrawer } from "./MessageDetailDrawer";
import { SideDrawer } from "./SideDrawer";
import { StatusPill } from "./StatusPill";

const OPERATING_STATUS_LABELS = {
  FA00: "故障（FA00）",
  FA01: "正常（FA01）",
};

const SOURCE_ROWS = [
  { key: "mem001", code: "MEM.001.002", label: "渠道主数据通知" },
  { key: "ccm005", code: "CCM.005.002", label: "登录/退出请求" },
  { key: "ccm006", code: "CCM.006.002", label: "登录/退出应答" },
  { key: "ccm007", code: "CCM.007.002", label: "强制退出通知" },
  { key: "ccm014", code: "CCM.014.002", label: "运行状态通知" },
];

function formatDate(value) {
  if (!value) return "-";
  return String(value).slice(0, 10);
}

/**
 * 渠道详情抽屉：集中核对渠道主数据、CCM 登录会话和 CCM014 运行状态，并可追溯到来源报文。
 *
 * <p>数据来自 `GET /api/channel-sessions/{channelCode}/diagnostics`；点击来源报文时
 * 在该抽屉之上再叠一层报文详情抽屉（与票据查询的报文抽屉同一组件），不离开当前页面。
 */
export function ChannelDiagnostics({
  channelCode,
  channelStatusLabels,
  sessionStatusLabels,
  channelTypeLabels = {},
  onClose,
  refreshKey,
}) {
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [messageId, setMessageId] = useState(null);
  const [messageDetail, setMessageDetail] = useState(null);
  const [messageLoading, setMessageLoading] = useState(false);
  const [messageError, setMessageError] = useState("");
  const [messageNotice, setMessageNotice] = useState("");

  useEffect(() => {
    const controller = new AbortController();
    setError("");
    fetch(`/api/channel-sessions/${channelCode}/diagnostics`, { signal: controller.signal })
      .then((response) => {
        if (response.status === 404) throw new Error("该渠道的主数据不存在");
        if (!response.ok) throw new Error(`渠道详情加载失败（HTTP ${response.status}）`);
        return response.json();
      })
      .then((result) => {
        if (!controller.signal.aborted) setData(result);
      })
      .catch((exception) => {
        if (!controller.signal.aborted) setError(exception.message);
      });
    return () => controller.abort();
  }, [channelCode, refreshKey]);

  const openMessageDetail = useCallback((id) => {
    setMessageNotice("");
    setMessageId(id);
  }, []);

  useEffect(() => {
    if (!messageId) {
      setMessageDetail(null);
      setMessageError("");
      setMessageLoading(false);
      return undefined;
    }
    const controller = new AbortController();
    setMessageLoading(true);
    setMessageError("");
    fetch(`/api/messages/${messageId}`, { signal: controller.signal })
      .then((response) => {
        if (!response.ok) throw new Error(`报文详情加载失败（HTTP ${response.status}）`);
        return response.json();
      })
      .then((result) => {
        if (!controller.signal.aborted) setMessageDetail(result);
      })
      .catch((exception) => {
        if (!controller.signal.aborted) {
          setMessageDetail(null);
          setMessageError(exception.message);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) setMessageLoading(false);
      });
    return () => controller.abort();
  }, [messageId]);

  const copyXml = async (xml) => {
    const ok = await copyTextSafe(xml);
    setMessageNotice(ok ? "原始 XML 已复制" : "复制失败，请手动选择 XML 内容");
  };

  const downloadXml = (xml, fileName) => {
    const url = URL.createObjectURL(new Blob([xml], { type: "application/xml;charset=utf-8" }));
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = fileName;
    anchor.click();
    URL.revokeObjectURL(url);
  };

  const channel = data?.channel;
  const session = data?.session;
  const operating = data?.operatingStatus;
  const sources = data?.sources ?? {};
  const availableSources = SOURCE_ROWS.filter((row) => sources[row.key]);

  return (
    <>
      <SideDrawer
        open
        title="渠道详情"
        subtitle={`${channelCode}${channel?.channelName ? ` · ${channel.channelName}` : ""}`}
        hint="核对 MEM001 主数据、CCM005/006/007 登录会话和 CCM014 运行状态，并可追溯到来源报文。"
        onClose={onClose}
      >
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        {!data && !error && (
          <p className="muted" role="status">
            正在加载渠道详情…
          </p>
        )}
        {data && (
          <div className="channel-detail">
            <div className="channel-detail-overview">
              <article>
                <span className="channel-detail-label">渠道主数据</span>
                <StatusPill value={channel.channelStatus} labels={channelStatusLabels} />
                <small>生效日期 {formatDate(channel.effectiveFrom)}</small>
              </article>
              <article>
                <span className="channel-detail-label">登录会话</span>
                <StatusPill value={session.sessionStatus} labels={sessionStatusLabels} />
                <small>
                  {session.updatedAt ? `更新 ${formatTime(session.updatedAt)}` : "未建立会话"}
                </small>
              </article>
              <article>
                <span className="channel-detail-label">运行状态</span>
                {operating ? (
                  <StatusPill
                    value={operating.memSysStatus}
                    labels={OPERATING_STATUS_LABELS}
                  />
                ) : (
                  <span className="pill">正常（未登记故障）</span>
                )}
                <small>
                  {operating
                    ? `更新 ${formatTime(operating.statusChangedAt)}`
                    : "没有 CCM014 故障记录"}
                </small>
              </article>
            </div>

            <section className="channel-detail-section">
              <h3>渠道主数据</h3>
              <dl className="channel-detail-metadata">
                <div>
                  <dt>渠道代码</dt>
                  <dd className="mono">{channel.channelCode}</dd>
                </div>
                <div>
                  <dt>渠道名称</dt>
                  <dd>{channel.channelName ?? "-"}</dd>
                </div>
                <div>
                  <dt>渠道类别</dt>
                  <dd>
                    {channelTypeLabels[channel.channelType] ??
                      channel.channelType ??
                      "-"}
                  </dd>
                </div>
                <div>
                  <dt>统一社会信用代码</dt>
                  <dd className="mono">{channel.socCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>清算行号</dt>
                  <dd className="mono">{channel.clearingBankCode ?? "-"}</dd>
                </div>
                <div>
                  <dt>生效日期</dt>
                  <dd>{formatDate(channel.effectiveFrom)}</dd>
                </div>
              </dl>
            </section>

            <section className="channel-detail-section">
              <h3>来源报文</h3>
              {availableSources.length === 0 && (
                <p className="muted">暂无可追溯的来源报文</p>
              )}
              {availableSources.length > 0 && (
                <ul className="channel-detail-sources">
                  {availableSources.map((row) => (
                    <li key={row.key}>
                      <span className="channel-detail-source-code">{row.code}</span>
                      <span className="channel-detail-source-label">{row.label}</span>
                      <button
                        type="button"
                        className="link-button"
                        onClick={() => openMessageDetail(sources[row.key])}
                      >
                        查看报文 #{sources[row.key]}
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </section>

            <section className="channel-detail-section">
              <h3>按此渠道查看</h3>
              <div className="channel-detail-links">
                <a
                  className="ghost button-link"
                  href={`#public-control?channel=${channelCode}`}
                >
                  CCM013 证书绑定
                </a>
                <a
                  className="ghost button-link"
                  href={`#security?channel=${channelCode}`}
                >
                  PKM 公钥登记
                </a>
              </div>
            </section>
          </div>
        )}
      </SideDrawer>
      <MessageDetailDrawer
        nested
        open={Boolean(messageId)}
        detail={messageDetail}
        detailOriginalMessageCode={messageDetail?.message?.originalMessageCode ?? null}
        loading={messageLoading}
        error={messageError}
        sendAction={() => {}}
        copyXml={copyXml}
        downloadXml={downloadXml}
        sourceLabel={`来自渠道 ${channelCode} 的来源报文`}
        hint="关闭后回到渠道详情，可继续核对主数据、会话和运行状态"
        onClose={() => {
          setMessageNotice("");
          setMessageId(null);
        }}
      >
        {messageNotice && <p className="muted">{messageNotice}</p>}
      </MessageDetailDrawer>
    </>
  );
}
