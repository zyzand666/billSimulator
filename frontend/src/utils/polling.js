/**
 * 串行安全轮询调度器：必须等上一次异步任务完成后再安排下一次延迟，避免后端响应变慢时请求重叠堆积；
 * 同时支持页面隐藏暂停、切回前台立即恢复，以及清理时通过 AbortController 取消在途请求。
 */
export function startGuardedPoll(task, intervalMs, options = {}) {
  const {
    immediate = false,
    shouldRun = () => true,
    pauseWhenHidden = true,
  } = options;
  let disposed = false;
  let timerId = null;
  let inFlight = false;
  let activeController = null;

  const scheduleNext = (delay = intervalMs) => {
    if (disposed) return;
    if (timerId !== null) {
      window.clearTimeout(timerId);
    }
    timerId = window.setTimeout(runTick, delay);
  };

  const runTick = async () => {
    timerId = null;
    if (disposed) return;
    if (
      inFlight ||
      (pauseWhenHidden && document.visibilityState === "hidden") ||
      !shouldRun()
    ) {
      scheduleNext(intervalMs);
      return;
    }
    inFlight = true;
    const controller = new AbortController();
    activeController = controller;
    try {
      await task(controller.signal);
    } catch (error) {
      if (error?.name !== "AbortError") {
        // 业务错误由 task 内部处理，调度器继续按周期运行。
      }
    } finally {
      if (activeController === controller) {
        activeController = null;
      }
      inFlight = false;
      scheduleNext(intervalMs);
    }
  };

  const handleVisibilityChange = () => {
    if (disposed || !pauseWhenHidden) return;
    if (document.visibilityState === "visible" && !inFlight && shouldRun()) {
      scheduleNext(120);
    }
  };

  if (pauseWhenHidden && typeof document !== "undefined") {
    document.addEventListener("visibilitychange", handleVisibilityChange);
  }

  if (immediate) {
    runTick();
  } else {
    scheduleNext(intervalMs);
  }

  return () => {
    disposed = true;
    if (timerId !== null) {
      window.clearTimeout(timerId);
      timerId = null;
    }
    if (activeController) {
      activeController.abort();
      activeController = null;
    }
    if (pauseWhenHidden && typeof document !== "undefined") {
      document.removeEventListener("visibilitychange", handleVisibilityChange);
    }
  };
}
