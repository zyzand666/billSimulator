import { memo, useEffect, useRef, useState } from "react";
import { startGuardedPoll } from "../utils/polling";

function percent(value) {
  return value === null || value === undefined ? "-" : `${value}%`;
}

function megabytes(value) {
  return value === null || value === undefined ? "-" : `${value} MB`;
}

function uptime(seconds) {
  if (!Number.isFinite(seconds)) return "-";
  const total = Math.max(0, Math.floor(seconds));
  const days = Math.floor(total / 86400);
  const hours = Math.floor((total % 86400) / 3600);
  const minutes = Math.floor((total % 3600) / 60);
  if (days > 0) return `${days} 天 ${hours} 小时`;
  if (hours > 0) return `${hours} 小时 ${minutes} 分`;
  return `${minutes} 分 ${total % 60} 秒`;
}

/**
 * 页面右下角的系统资源监控。
 *
 * <p>每 5 秒轮询 `/api/system/metrics`，收起时只显示 CPU、进程内存和数据库连接，
 * 展开后展示完整快照。组件挂在应用外壳上，所有页面共用；不阻塞业务操作。
 */
export const SystemMonitor = memo(function SystemMonitor({
  intervalSeconds = 5,
  autoRefresh = true,
}) {
  const pollIntervalMs = Math.max(2, Number(intervalSeconds) || 5) * 1000;
  const [open, setOpen] = useState(false);
  const [metrics, setMetrics] = useState(null);
  const [error, setError] = useState("");
  const requestIdRef = useRef(0);
  const autoRefreshRef = useRef(autoRefresh);
  useEffect(() => {
    autoRefreshRef.current = autoRefresh;
  }, [autoRefresh]);

  useEffect(() => {
    let cancelled = false;
    const load = async (signal) => {
      const requestId = ++requestIdRef.current;
      try {
        const response = await fetch("/api/system/metrics", { signal });
        if (!response.ok) {
          throw new Error(`HTTP ${response.status}`);
        }
        const body = await response.json();
        if (!cancelled && requestId === requestIdRef.current) {
          setMetrics(body);
          setError("");
        }
      } catch (exception) {
        if (exception?.name === "AbortError") return;
        if (!cancelled && requestId === requestIdRef.current) {
          setError(exception.message);
        }
      }
    };
    load();
    const stopPoll = startGuardedPoll(load, pollIntervalMs, {
      immediate: false,
      shouldRun: () => autoRefreshRef.current,
      pauseWhenHidden: true,
    });
    return () => {
      cancelled = true;
      stopPoll();
    };
  }, [pollIntervalMs]);

  const db = metrics?.db ?? {};
  const heapUsedPercent = metrics?.heapUsedPercent;
  const memorySource = metrics?.processMemorySource;

  return (
    <aside className={`sys-monitor${open ? " open" : ""}`} aria-label="系统资源监控">
      {open && (
        <div className="sys-monitor-panel" role="region" aria-label="资源监控详情">
          <div className="sys-monitor-head">
            <strong>系统资源</strong>
            <span className="sys-monitor-sub">
              {metrics?.osName ?? "-"} · {metrics?.osArch ?? "-"} ·{" "}
              {metrics?.processorCount ?? "-"} 核
            </span>
          </div>

          <span className="sys-monitor-section">进程</span>
          <dl className="sys-monitor-grid">
            <dt>进程 CPU</dt>
            <dd>{percent(metrics?.processCpuPercent)}</dd>
            <dt>系统 CPU</dt>
            <dd>{percent(metrics?.systemCpuPercent)}</dd>
            <dt>系统负载</dt>
            <dd>
              {metrics?.systemLoadAverage === null ||
              metrics?.systemLoadAverage === undefined
                ? "-"
                : metrics.systemLoadAverage}
            </dd>
            <dt>内存（{memorySource === "RSS" ? "常驻" : "虚拟"}）</dt>
            <dd>{megabytes(metrics?.processMemoryMb)}</dd>
            <dt>线程数</dt>
            <dd>
              {metrics?.threadCount ?? "-"} / {metrics?.peakThreadCount ?? "-"}
            </dd>
            <dt>运行时长</dt>
            <dd>{uptime(metrics?.uptimeSeconds)}</dd>
          </dl>

          <span className="sys-monitor-section">JVM 堆内存</span>
          <div className="sys-monitor-bar-track" aria-hidden="true">
            <span style={{ width: `${Math.min(100, heapUsedPercent ?? 0)}%` }} />
          </div>
          <dl className="sys-monitor-grid">
            <dt>已用 / 上限</dt>
            <dd>
              {megabytes(metrics?.heapUsedMb)} / {megabytes(metrics?.heapMaxMb)}
            </dd>
            <dt>非堆内存</dt>
            <dd>{megabytes(metrics?.nonHeapUsedMb)}</dd>
          </dl>

          <span className="sys-monitor-section">数据库连接</span>
          <dl className="sys-monitor-grid">
            <dt>活跃 / 空闲</dt>
            <dd>
              {db.active ?? "-"} / {db.idle ?? "-"}
            </dd>
            <dt>已建 / 上限</dt>
            <dd>
              {db.total ?? "-"} / {db.maximumPoolSize ?? "-"}
            </dd>
            <dt>活跃峰值</dt>
            <dd>
              近 1 分钟 {db.activeRecentPeak ?? 0} · 累计 {db.activePeak ?? 0}
            </dd>
            <dt>等待获取</dt>
            <dd>{db.waiting ?? "-"}</dd>
            <dt>连接池</dt>
            <dd>{db.poolName ?? "-"}</dd>
          </dl>

          {error && <p className="sys-monitor-error">监控不可用：{error}</p>}
        </div>
      )}

      <button
        type="button"
        className="sys-monitor-bar"
        aria-expanded={open}
        title={
          open
            ? "点击收起系统资源监控"
            : error
              ? `系统资源监控不可用：${error}（点击查看详情）`
              : `系统资源监控 · CPU ${percent(metrics?.processCpuPercent)} · 内存 ${megabytes(metrics?.processMemoryMb)} · 连接 ${db.active ?? "-"}/${db.maximumPoolSize ?? "-"}（点击展开详情）`
        }
        onClick={() => setOpen((current) => !current)}
      >
        <span
          className={`sys-monitor-dot${error ? " error" : ""}`}
          aria-hidden="true"
        />
        {error ? (
          <span className="sys-monitor-error">监控不可用</span>
        ) : open ? (
          <>
            <span>
              CPU <b>{percent(metrics?.processCpuPercent)}</b>
            </span>
            <span>
              内存 <b>{megabytes(metrics?.processMemoryMb)}</b>
            </span>
            <span>
              连接{" "}
              <b>
                {db.active ?? "-"}/{db.maximumPoolSize ?? "-"}
              </b>
            </span>
          </>
        ) : (
          <span className="sys-monitor-compact">
            CPU <b>{percent(metrics?.processCpuPercent)}</b>
          </span>
        )}
        <span className="sys-monitor-caret" aria-hidden="true">
          {open ? "▾" : "▴"}
        </span>
      </button>
    </aside>
  );
});
