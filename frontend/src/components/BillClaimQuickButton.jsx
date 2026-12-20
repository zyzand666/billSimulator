import { useCallback, useEffect, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import { FilterCombobox } from "./FilterCombobox";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import "../styles/smartRouting.css";

/**
 * 票据详情快捷操作栏的「📌 认领下行」按钮与弹窗。
 * 允许开发者在票据查询中一键将指定票据包后续下行绑定到自己的工作站或自定义回调地址。
 */
export function BillClaimQuickButton({
  packageNo,
  channelHint = "*",
  externalOpen = false,
  onExternalClose,
  hideTrigger = false,
}) {
  const [claims, setClaims] = useState([]);
  const [workstations, setWorkstations] = useState([]);
  const [currentClientIp, setCurrentClientIp] = useState("");
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [selectedWsId, setSelectedWsId] = useState("");
  const [customUrl, setCustomUrl] = useState("");
  const [channelCode, setChannelCode] = useState("*");
  const [remark, setRemark] = useState("");
  const [feedback, setFeedback] = useState("");
  const [error, setError] = useState("");

  const loadClaims = useCallback(async () => {
    if (!packageNo) {
      setClaims([]);
      return;
    }
    try {
      const res = await fetch(
        `/api/downlinks/smart-routing/bill-claims/by-package?packageNo=${encodeURIComponent(
          packageNo,
        )}`,
      );
      if (res.ok) {
        const body = await res.json();
        setClaims(Array.isArray(body.claims) ? body.claims : []);
        if (body.currentClientIp) setCurrentClientIp(body.currentClientIp);
      }
    } catch {
      // 忽略静默查询错误
    }
  }, [packageNo]);

  useEffect(() => {
    loadClaims();
  }, [loadClaims]);

  const closeModal = useCallback(() => {
    setOpen(false);
    onExternalClose?.();
  }, [onExternalClose]);

  useEffect(() => {
    if (!open) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        if (
          document.querySelector(
            '[data-popup-layer="true"], .dp-popover, [role="listbox"]',
          )
        ) {
          return;
        }
        event.preventDefault();
        event.stopPropagation();
        closeModal();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, closeModal]);

  const openModal = useCallback(async () => {
    setOpen(true);
    setFeedback("");
    setError("");
    setChannelCode(
      channelHint && /^[0-9]{6}$/.test(channelHint) ? channelHint : "*",
    );
    try {
      const res = await fetch("/api/downlinks/smart-routing");
      if (res.ok) {
        const body = await res.json();
        const list = Array.isArray(body.workstations) ? body.workstations : [];
        setWorkstations(list);
        const ip = body.currentClientIp || "";
        setCurrentClientIp(ip);
        const myWs = list.find(
          (w) => w.workstationIp && ip && w.workstationIp === ip && w.enabled === 1,
        );
        const picked = myWs || (list.length > 0 ? list[0] : null);
        if (picked) {
          setSelectedWsId(String(picked.id));
          if (picked.channelCode && /^[0-9]{6}$/.test(picked.channelCode)) {
            setChannelCode(picked.channelCode);
          }
        } else {
          setSelectedWsId("");
        }
      }
    } catch {
      // 保留表单可用
    }
  }, [channelHint]);

  useEffect(() => {
    if (externalOpen && packageNo) {
      openModal();
    }
  }, [externalOpen, packageNo, openModal]);

  const activeClaims = claims.filter((c) => c.enabled === 1);
  const primaryClaim = activeClaims[0] || null;

  const workstationOptions = useMemo(
    () =>
      workstations.map((ws) => ({
        value: String(ws.id),
        primary: `${ws.devName}${ws.workstationIp === currentClientIp ? "（本机）" : ""}`,
        secondary: ws.callbackUrl,
      })),
    [workstations, currentClientIp],
  );

  const handleSaveClaim = async (event) => {
    event.preventDefault();
    setBusy(true);
    setError("");
    setFeedback("");
    try {
      const res = await fetch("/api/downlinks/smart-routing/bill-claims", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          packageNo,
          channelCode,
          workstationId: selectedWsId ? Number(selectedWsId) : null,
          overrideEndpointUrl: selectedWsId ? "" : customUrl.trim(),
          remark: remark.trim(),
        }),
      });
      const body = await res.json().catch(() => ({}));
      if (!res.ok) throw new Error(body.message || "认领失败");
      await loadClaims();
      const okMsg = "已认领该票据包，后续相关异步下行将优先发往所选目标！";
      setFeedback(okMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: okMsg, tone: "success" });
    } catch (err) {
      const errMsg = err.message || "认领失败";
      setError(errMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: errMsg, tone: "error" });
    } finally {
      setBusy(false);
    }
  };

  const handleRelease = async (claimId) => {
    setBusy(true);
    setError("");
    setFeedback("");
    try {
      const res = await fetch(`/api/downlinks/smart-routing/rules/${claimId}`, {
        method: "DELETE",
      });
      if (!res.ok) throw new Error("释放失败");
      await loadClaims();
      const relMsg = "已释放认领，恢复按血缘/规则/渠道路由。";
      setFeedback(relMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: relMsg, tone: "success" });
    } catch (err) {
      const errMsg = err.message || "释放失败";
      setError(errMsg);
      emitAppEvent(APP_EVENTS.NOTIFY, { message: errMsg, tone: "error" });
    } finally {
      setBusy(false);
    }
  };

  if (!packageNo) return null;

  return (
    <>
      {!hideTrigger && (
        <button
          type="button"
          className={`bill-claim-trigger${primaryClaim ? " is-claimed" : ""}`}
          onClick={openModal}
          title={
            primaryClaim
              ? `已认领给 ${primaryClaim.workstationName || primaryClaim.overrideEndpointUrl}（点击切换或释放）`
              : "将该票据包（含拆出子票）后续异步下行定向分流到你的本机开发工作站"
          }
        >
          {primaryClaim
            ? `📌 已认领 · ${primaryClaim.workstationName || "自定义"}`
            : "📌 认领下行"}
        </button>
      )}

      {open &&
        createPortal(
          <div
            className="bill-claim-modal-backdrop"
            onClick={(e) => {
              if (e.target === e.currentTarget) closeModal();
            }}
          >
            <div className="bill-claim-modal" role="dialog" aria-label="认领票据包下行路由">
              <div className="bill-claim-modal-head">
                <h3>📌 定向接收该票据包的异步下行</h3>
                <button type="button" className="ghost" onClick={closeModal}>
                  关闭
                </button>
              </div>
              <p style={{ margin: 0, fontSize: 12, lineHeight: 1.5, color: "#5f7285" }}>
                绑定后，这张票（含后续拆出的子票）产生的所有异步下行报文都会优先推送到你指定的本机地址，避免多人共用同一外部渠道联调时互相抢收报文。
              </p>
              <div className="mono" style={{ fontSize: 12, color: "#334a60" }}>
                票据包号：{packageNo}
              </div>

              {claims.length > 0 && (
                <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
                  <strong style={{ fontSize: 12 }}>当前已绑定的本机接收目标：</strong>
                  {claims.map((c) => (
                    <div key={c.id} className="downlink-override-item">
                      <span className="sr-pill is-amber">
                        {c.workstationName || "自定义地址"}
                      </span>
                      <span className="mono downlink-override-url">
                        {c.channelCode === "*" ? "全渠道" : `渠道 ${c.channelCode}`} ·{" "}
                        {c.workstationCallbackUrl || c.overrideEndpointUrl}
                      </span>
                      <button
                        type="button"
                        className="ghost danger-action"
                        disabled={busy}
                        onClick={() => handleRelease(c.id)}
                      >
                        解除绑定
                      </button>
                    </div>
                  ))}
                </div>
              )}

              <form onSubmit={handleSaveClaim} style={{ display: "flex", flexDirection: "column", gap: 10 }}>
                <FilterCombobox
                  id="bill-claim-workstation"
                  label="接收报文的本机工作站"
                  value={selectedWsId}
                  onChange={(nextId) => {
                    setSelectedWsId(nextId);
                    const ws = workstations.find((w) => String(w.id) === String(nextId));
                    if (ws && ws.channelCode && /^[0-9]{6}$/.test(ws.channelCode)) {
                      setChannelCode(ws.channelCode);
                    }
                  }}
                  options={workstationOptions}
                  emptyLabel="不选工作站，手动填写回调地址"
                  fieldClassName="sr-field"
                  hint="选择已在「异步下行 → 工作站名片」登记的开发者本机，或直接填写下方自定义地址。"
                />

                {!selectedWsId && (
                  <label className="sr-field">
                    <span>自定义本机回调地址</span>
                    <input
                      className="mono"
                      value={customUrl}
                      onChange={(e) => setCustomUrl(e.target.value)}
                      placeholder={
                        currentClientIp
                          ? `http://${currentClientIp}:8081/cpes/downlink`
                          : "http://10.1.2.11:8081/cpes/downlink"
                      }
                      required
                    />
                  </label>
                )}

                <div className="sr-form-grid">
                  <label className="sr-field">
                    <span>生效渠道范围</span>
                    <input
                      className="mono"
                      value={channelCode}
                      onChange={(e) => setChannelCode(e.target.value)}
                      placeholder="* 表示所有渠道，或填 6 位渠道号"
                    />
                  </label>
                  <label className="sr-field">
                    <span>备注（可选）</span>
                    <input
                      value={remark}
                      onChange={(e) => setRemark(e.target.value)}
                      placeholder="例如：张三本地调试用"
                    />
                  </label>
                </div>

                {feedback && (
                  <p className="public-control-notice" role="status" style={{ margin: 0 }}>
                    {feedback}
                  </p>
                )}
                {error && (
                  <p className="public-control-error" role="alert" style={{ margin: 0 }}>
                    {error}
                  </p>
                )}

                <div className="sr-form-actions" style={{ justifyContent: "flex-end" }}>
                  <button type="button" className="ghost" onClick={closeModal}>
                    取消
                  </button>
                  <button type="submit" className="primary" disabled={busy}>
                    {busy ? "保存中…" : "确认认领"}
                  </button>
                </div>
              </form>
            </div>
          </div>,
          document.body,
        )}
    </>
  );
}
