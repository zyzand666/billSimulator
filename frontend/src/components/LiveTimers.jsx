import { memo, useEffect, useState } from "react";
import { formatDuration } from "../utils/formatters";

/**
 * 叶子级本地时钟组件：将 1Hz 定时更新隔离在单个文本节点内，避免触发大页面根组件每秒整树重绘。
 */
export const LiveClock = memo(function LiveClock({ prefix = "" }) {
  const [clockText, setClockText] = useState(() =>
    new Date().toLocaleTimeString("zh-CN", { hour12: false }),
  );

  useEffect(() => {
    const update = () => {
      if (document.visibilityState === "visible") {
        setClockText(new Date().toLocaleTimeString("zh-CN", { hour12: false }));
      }
    };
    const timer = window.setInterval(update, 1000);
    document.addEventListener("visibilitychange", update);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", update);
    };
  }, []);

  return (
    <>
      {prefix}
      {clockText}
    </>
  );
});

/**
 * 叶子级 TTL 倒计时组件：按秒递减展示剩余时长，仅更新当前节点且在后台标签页自动休眠。
 */
export const TtlCountdown = memo(function TtlCountdown({
  baseSeconds,
  fetchedAt,
  active = true,
  format,
}) {
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    setNow(Date.now());
    if (!active || !Number.isFinite(Number(baseSeconds)) || Number(baseSeconds) <= 0) {
      return undefined;
    }
    const tick = () => {
      if (document.visibilityState === "visible") {
        setNow(Date.now());
      }
    };
    const timer = window.setInterval(tick, 1000);
    document.addEventListener("visibilitychange", tick);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", tick);
    };
  }, [active, baseSeconds, fetchedAt]);

  const elapsed = active ? Math.max(0, Math.floor((now - fetchedAt) / 1000)) : 0;
  const remaining = active
    ? Math.max(0, Number(baseSeconds || 0) - elapsed)
    : 0;
  return format ? format(remaining) : String(remaining);
});

/**
 * 叶子级耗时展示组件：仅在任务进行中（无 finishedAt）时每秒更新，完成后停止定时器。
 */
export const LiveDuration = memo(function LiveDuration({
  startedAt,
  finishedAt,
  running = false,
}) {
  const [, setTick] = useState(0);

  useEffect(() => {
    if (!running || !startedAt || finishedAt) return undefined;
    const tick = () => {
      if (document.visibilityState === "visible") {
        setTick((value) => value + 1);
      }
    };
    const timer = window.setInterval(tick, 1000);
    document.addEventListener("visibilitychange", tick);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", tick);
    };
  }, [running, startedAt, finishedAt]);

  if (!startedAt) return "—";
  return formatDuration(startedAt, finishedAt);
});
