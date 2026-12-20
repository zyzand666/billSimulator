import { useCallback, useEffect, useState } from "react";

function readInitialDensity() {
  try {
    const saved = window.localStorage.getItem("ui-density");
    if (saved === "compact" || saved === "comfortable") {
      return saved;
    }
    if (window.innerHeight <= 820 || window.innerWidth <= 1440) {
      return "compact";
    }
    return "comfortable";
  } catch {
    return "comfortable";
  }
}

function readBoundedNumber(key, min, max, fallback) {
  try {
    const saved = Number(window.localStorage.getItem(key));
    return Number.isFinite(saved) && saved >= min && saved <= max
      ? saved
      : fallback;
  } catch {
    return fallback;
  }
}

/**
 * 浏览器本地展示偏好（表格密度、字号偏移、资源监控采样间隔），仅存 localStorage。
 */
export function useUiPreferences(showNotice) {
  const [density, setDensity] = useState(readInitialDensity);
  const [tableFontSize, setTableFontSize] = useState(() =>
    readBoundedNumber("ui-table-font-size", 12, 22, 15),
  );
  const [fontOffsetPx, setFontOffsetPx] = useState(() =>
    readBoundedNumber("ui-font-offset-px", -4, 6, 0),
  );
  const [monitorIntervalSeconds, setMonitorIntervalSeconds] = useState(() =>
    readBoundedNumber("ui-monitor-interval-seconds", 2, 60, 5),
  );

  useEffect(() => {
    document.body.dataset.density = density;
  }, [density]);

  useEffect(() => {
    document.documentElement.style.setProperty(
      "--table-number-font-size",
      `${tableFontSize}px`,
    );
  }, [tableFontSize]);

  useEffect(() => {
    document.documentElement.style.setProperty(
      "--font-size-offset",
      `${fontOffsetPx}px`,
    );
  }, [fontOffsetPx]);

  const handleDensityChange = useCallback((nextDensity) => {
    const normalized = nextDensity === "compact" ? "compact" : "comfortable";
    setDensity(normalized);
    try {
      window.localStorage.setItem("ui-density", normalized);
    } catch {
      // 本地存储不可用时仅影响记忆，不影响当前密度。
    }
  }, []);

  const updateTableFontSize = useCallback(
    (size) => {
      const parsed = Number(size);
      if (!Number.isFinite(parsed) || parsed < 12 || parsed > 22) return;
      setTableFontSize(parsed);
      try {
        window.localStorage.setItem("ui-table-font-size", String(parsed));
      } catch {
        // 忽略本地存储异常
      }
      showNotice?.(`表格数据字号已设置为 ${parsed}px（仅当前浏览器生效）`);
    },
    [showNotice],
  );

  const updateFontOffset = useCallback(
    (offset) => {
      const parsed = Number(offset);
      if (!Number.isFinite(parsed) || parsed < -4 || parsed > 6) return;
      setFontOffsetPx(parsed);
      try {
        window.localStorage.setItem("ui-font-offset-px", String(parsed));
      } catch {
        // 忽略本地存储异常
      }
      showNotice?.(
        parsed === 0
          ? "全站字号已恢复标准（仅当前浏览器生效）"
          : `全站字号已${parsed > 0 ? "增大" : "减小"} ${Math.abs(parsed)}px（仅当前浏览器生效）`,
      );
    },
    [showNotice],
  );

  const updateMonitorInterval = useCallback(
    (seconds) => {
      const parsed = Number(seconds);
      if (!Number.isFinite(parsed) || parsed < 2 || parsed > 60) return;
      setMonitorIntervalSeconds(parsed);
      try {
        window.localStorage.setItem("ui-monitor-interval-seconds", String(parsed));
      } catch {
        // 忽略本地存储异常
      }
      showNotice?.(`资源监控刷新间隔已设置为 ${parsed} 秒（仅当前浏览器生效）`);
    },
    [showNotice],
  );

  return {
    density,
    handleDensityChange,
    tableFontSize,
    fontOffsetPx,
    monitorIntervalSeconds,
    updateTableFontSize,
    updateFontOffset,
    updateMonitorInterval,
  };
}
