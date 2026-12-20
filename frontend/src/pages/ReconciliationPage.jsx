import { Fragment, useEffect, useMemo, useRef, useState } from "react";
import { createPortal } from "react-dom";
import "../styles/reconciliation.css";
import { BillDetailDrawer } from "../components/BillDetailDrawer";
import { DatePicker } from "../components/DatePicker";
import { DayEndFileSet } from "../components/DayEndFileSet";
import { DetailHint } from "../components/DetailHint";
import { FileContentPreview } from "../components/FileContentPreview";
import { FilterCombobox } from "../components/FilterCombobox";
import { MessageDetailDrawer } from "../components/MessageDetailDrawer";
import { PaginationBar } from "../components/PaginationBar";
import { SideDrawer } from "../components/SideDrawer";
import { StatusPill } from "../components/StatusPill";
import { TimeCell } from "../components/TimeCell";
import { APP_EVENTS, emitAppEvent } from "../utils/eventBus";
import {
  FILE_RUN_MODE_LABELS,
  FILE_TYPE_META,
  buildDifferenceFieldRows,
  detectFileTypeFromName,
  extractChannelFromFileName,
  formatFileBytes,
} from "../constants/fileSchemas";
import {
  FILE_STATUS_LABELS,
  FILE_TYPE_LABELS,
  RECON_STATUS_LABELS,
  TRANSFER_STATUS_LABELS,
  TRANSFER_TYPE_LABELS,
} from "../constants/labels";
import { formatTime } from "../utils/formatters";

const DIFFERENCE_LABELS = {
  MISSING_LOCAL: "本地缺失",
  MISSING_EXTERNAL: "外部缺失",
  FIELD_MISMATCH: "字段不一致",
  AMOUNT_MISMATCH: "金额或区间不一致",
  STATUS_MISMATCH: "状态不一致",
  DUPLICATE: "重复记录",
  FORMAT_ERROR: "格式错误",
};

// 当日文件集的固定展示顺序：六类附录文件在前，完成标记压轴。
const FILE_TYPE_ORDER = [
  "MESSAGE_RECONCILIATION",
  "CLEARING_SETTLEMENT_DETAIL",
  "SETTLED_BILL",
  "PROMPT_PAYMENT_UNPAID",
  "BATCH_CLEARING_PREDICTION",
  "ACCEPTED_MATURITY_HISTORY",
  "COMPLETION_MARKER",
];

const EXPECTED_FILE_TYPES = FILE_TYPE_ORDER.filter(
  (type) => type !== "COMPLETION_MARKER",
);

const MULTI_CHANNEL_FILE_TYPES = new Set(EXPECTED_FILE_TYPES);

const OPTIONAL_MISSING_TYPES = new Set([
  "SETTLED_BILL",
  "ACCEPTED_MATURITY_HISTORY",
]);

const WEEKDAY_NAMES = ["日", "一", "二", "三", "四", "五", "六"];

const RECON_STATUS_FILTER_OPTIONS = [
  { value: "", label: "全部状态" },
  { value: "MISMATCHED", label: "存在差异" },
  { value: "BALANCED", label: "已平账" },
  { value: "FAILED", label: "对账失败" },
  { value: "RUNNING", label: "对账中" },
];

const pad2 = (value) => String(value).padStart(2, "0");

function shiftIsoDate(isoDate, days) {
  if (!isoDate) return isoDate;
  const date = new Date(`${isoDate}T00:00:00`);
  if (Number.isNaN(date.getTime())) return isoDate;
  date.setDate(date.getDate() + days);
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}`;
}

function weekdayOf(isoDate) {
  if (!isoDate) return "";
  const date = new Date(`${isoDate}T00:00:00`);
  if (Number.isNaN(date.getTime())) return "";
  return `周${WEEKDAY_NAMES[date.getDay()]}`;
}

const shortDateOf = (isoDate) =>
  isoDate ? `${isoDate.slice(5, 7)}-${isoDate.slice(8, 10)}` : "";

/**
 * 渲染文件名并对其中被分隔符包围的 6 位业务办理渠道代码做轻量高亮。
 */
function FileNameWithChannel({ fileName }) {
  const raw = String(fileName ?? "");
  if (!raw) return <>-</>;
  const match = raw.match(/(^|[-_])(\d{6})(?=[-_.]|$)/);
  if (!match || match.index === undefined) return <>{raw}</>;
  const prefixEnd = match.index + match[1].length;
  const channel = match[2];
  return (
    <>
      {raw.slice(0, prefixEnd)}
      <span className="file-channel-inline">{channel}</span>
      {raw.slice(prefixEnd + channel.length)}
    </>
  );
}

export function ReconciliationPage({
  dayEndRunId,
  onOpenMessage,
  onOpenBill,
  copyXml,
  downloadXml,
  highlightedRowKey = null,
  fileJobs,
  fileTotal,
  fileBusinessDate,
  fileDayIndex,
  selectFileBusinessDate,
  currentBusinessDate,
  fileGenerate,
  setFileGenerate,
  fileDetail,
  setFileDetail,
  fileOperationLoading,
  generateFile,
  retryFile,
  transferFile,
  importReconciliationFile,
  generateDailyFileSet,
  loadFileDetail,
  reconciliationRuns,
  reconciliationTotal,
  reconciliationPage,
  reconciliationPageSize,
  setReconciliationPage,
  setReconciliationPageSize,
  reconciliationFilters,
  setReconciliationFilters,
  reconciliationDetail,
  setReconciliationDetail,
  loadReconciliationDetail,
  rerunReconciliation,
  handleReconciliationDifference,
  batchHandleReconciliationDifferences,
}) {
  // 主工作区 Tab 与文件筛选状态
  const [activeTab, setActiveTab] = useState("files");
  const [selectedTypeFilter, setSelectedTypeFilter] = useState("");
  const [selectedChannelFilter, setSelectedChannelFilter] = useState("");
  const [onlyNonEmpty, setOnlyNonEmpty] = useState(false);
  const [includeImports, setIncludeImports] = useState(false);
  const [showFileHistory, setShowFileHistory] = useState(false);
  const [fileSearch, setFileSearch] = useState("");

  // 上传弹层 & 手动单文件生成弹层
  const [uploadModalOpen, setUploadModalOpen] = useState(false);
  const [uploadDragging, setUploadDragging] = useState(false);
  const [pickedFile, setPickedFile] = useState(null);
  const [uploadFileType, setUploadFileType] = useState("MESSAGE_RECONCILIATION");
  const [autoDetectedType, setAutoDetectedType] = useState("");
  const uploadInputRef = useRef(null);

  const [singleGenOpen, setSingleGenOpen] = useState(false);

  // 文件详情抽屉内的内联传输调试表单 & 嵌套报文抽屉
  const [pushTarget, setPushTarget] = useState("EXTERNAL");
  const [pushReason, setPushReason] = useState("联调文件推送");
  const [simulateFailure, setSimulateFailure] = useState(false);

  const [nestedMsgState, setNestedMsgState] = useState({
    open: false,
    loading: false,
    detail: null,
    error: "",
  });

  // 对账差异抽屉状态
  const [differenceFilter, setDifferenceFilter] = useState("");
  const [onlyDiffFields, setOnlyDiffFields] = useState(true);
  const [selectedDiffIds, setSelectedDiffIds] = useState(() => new Set());
  const [sourceRequest, setSourceRequest] = useState(null);
  const [sourceError, setSourceError] = useState("");
  const [sourceBillId, setSourceBillId] = useState(null);

  // 外部拉取接口实时验证状态
  const [externalProbe, setExternalProbe] = useState({
    loading: false,
    status: null,
    total: null,
    error: "",
    checkedAt: "",
  });

  const nestedMsgRequestIdRef = useRef(0);
  const externalProbeRequestIdRef = useRef(0);

  const flashCopied = (label) => {
    emitAppEvent(APP_EVENTS.NOTIFY, {
      message: label,
      tone: "success",
      variant: "pill",
    });
  };

  const copyToClipboard = async (text, label) => {
    if (!text) return;
    let ok = false;
    if (navigator.clipboard?.writeText) {
      try {
        await navigator.clipboard.writeText(text);
        ok = true;
      } catch {
        ok = false;
      }
    }
    if (!ok) {
      try {
        const textarea = document.createElement("textarea");
        textarea.value = text;
        textarea.setAttribute("readonly", "");
        textarea.style.position = "fixed";
        textarea.style.top = "-9999px";
        document.body.appendChild(textarea);
        textarea.select();
        ok = document.execCommand("copy");
        document.body.removeChild(textarea);
      } catch {
        ok = false;
      }
    }
    flashCopied(ok ? label : "复制失败，请手动选择");
  };

  // 从日终页点击单个文件“详情”跳入时，自动打开对应文件详情抽屉。
  useEffect(() => {
    const query = window.location.hash.split("?")[1] || "";
    const fileId = new URLSearchParams(query).get("fileId");
    if (fileId && /^\d+$/.test(fileId) && loadFileDetail) {
      loadFileDetail(Number(fileId));
    }
  }, [dayEndRunId, loadFileDetail]);

  // 当日所有任务按类型分组（降序 id）
  const jobsByType = useMemo(() => {
    const map = new Map();
    for (const job of fileJobs) {
      if (!map.has(job.fileType)) map.set(job.fileType, []);
      map.get(job.fileType).push(job);
    }
    for (const jobs of map.values()) {
      jobs.sort((left, right) => Number(right.id) - Number(left.id));
    }
    return map;
  }, [fileJobs]);

  const orderedTypes = useMemo(
    () => FILE_TYPE_ORDER.filter((type) => jobsByType.has(type)),
    [jobsByType],
  );

  // 每个文件（按 fileName）只取最新版本；区分系统生成与外部导入
  const latestAllJobs = useMemo(() => {
    const rows = [];
    for (const type of orderedTypes) {
      const typeJobs = jobsByType.get(type);
      if (MULTI_CHANNEL_FILE_TYPES.has(type)) {
        const byFile = new Map();
        for (const job of typeJobs) {
          const key = `${job.runMode === "IMPORT" ? "IMP:" : "GEN:"}${
            job.fileName || `job:${job.id}`
          }`;
          const current = byFile.get(key);
          if (!current || Number(job.id) > Number(current.id)) {
            byFile.set(key, job);
          }
        }
        rows.push(...byFile.values());
      } else {
        rows.push(typeJobs[0]);
      }
    }
    return rows;
  }, [jobsByType, orderedTypes]);

  const latestGeneratedJobs = useMemo(
    () => latestAllJobs.filter((job) => job.runMode !== "IMPORT"),
    [latestAllJobs],
  );

  const importJobCount = useMemo(
    () => fileJobs.filter((job) => job.runMode === "IMPORT").length,
    [fileJobs],
  );

  const currentIds = useMemo(
    () => new Set(latestAllJobs.map((job) => job.id)),
    [latestAllJobs],
  );

  const historyCount = useMemo(
    () =>
      fileJobs.filter(
        (job) => !currentIds.has(job.id) && (includeImports || job.runMode !== "IMPORT"),
      ).length,
    [currentIds, fileJobs, includeImports],
  );

  // 从当前日所有文件提取 6 位渠道清单（用于渠道胶囊）
  const availableChannels = useMemo(() => {
    const set = new Set();
    for (const job of fileJobs) {
      if (!includeImports && job.runMode === "IMPORT") continue;
      const channel = extractChannelFromFileName(job.fileName);
      if (channel) set.add(channel);
    }
    return [...set].sort();
  }, [fileJobs, includeImports]);

  // 完备度矩阵汇总
  const hasCompletionMarker = useMemo(
    () => latestGeneratedJobs.some((job) => job.fileType === "COMPLETION_MARKER"),
    [latestGeneratedJobs],
  );

  const completenessCards = useMemo(
    () =>
      FILE_TYPE_ORDER.map((type) => {
        const meta = FILE_TYPE_META[type] ?? {
          code: type,
          shortLabel: FILE_TYPE_LABELS[type] ?? type,
          specRef: "",
          optional: false,
        };
        const jobs = latestGeneratedJobs.filter((job) => job.fileType === type);
        const failed = jobs.filter((job) => job.jobStatus === "FAILED").length;
        const available = jobs.filter((job) => job.artifactId).length;
        const totalRecords = jobs.reduce(
          (sum, job) => sum + (Number(job.recordCount) || 0),
          0,
        );
        const channels = new Set(
          jobs.map((job) => extractChannelFromFileName(job.fileName)).filter(Boolean),
        );
        let status = "missing";
        if (failed > 0) status = "failed";
        else if (available > 0) status = "ready";
        else if (hasCompletionMarker && OPTIONAL_MISSING_TYPES.has(type)) status = "optional";
        return {
          type,
          label: meta.shortLabel || FILE_TYPE_LABELS[type] || type,
          specRef: meta.specRef,
          jobsCount: jobs.length,
          channelCount: channels.size,
          totalRecords,
          failed,
          status,
        };
      }),
    [hasCompletionMarker, latestGeneratedJobs],
  );

  // 按筛选条件计算最终展示的文件行
  const displayRows = useMemo(() => {
    const base = showFileHistory
      ? orderedTypes.flatMap((type) => jobsByType.get(type))
      : latestAllJobs;
    const query = fileSearch.trim().toLowerCase();
    return base.filter((job) => {
      if (!includeImports && job.runMode === "IMPORT") return false;
      if (selectedTypeFilter && job.fileType !== selectedTypeFilter) return false;
      const channel = extractChannelFromFileName(job.fileName);
      if (selectedChannelFilter && channel !== selectedChannelFilter) return false;
      if (onlyNonEmpty && !(Number(job.recordCount) > 0)) return false;
      if (query) {
        const hay = `${job.fileName ?? ""} ${channel} ${job.id} ${
          FILE_TYPE_LABELS[job.fileType] ?? ""
        }`.toLowerCase();
        if (!hay.includes(query)) return false;
      }
      return true;
    });
  }, [
    fileSearch,
    includeImports,
    jobsByType,
    latestAllJobs,
    onlyNonEmpty,
    orderedTypes,
    selectedChannelFilter,
    selectedTypeFilter,
    showFileHistory,
  ]);

  // 外部拉取清单（仅系统生成且可下载的最新版本）
  const externalAvailableJobs = useMemo(
    () =>
      latestGeneratedJobs.filter(
        (job) => job.artifactId && job.jobStatus === "AVAILABLE",
      ),
    [latestGeneratedJobs],
  );

  // 对账运行差异汇总
  const differenceRun = reconciliationDetail?.run;
  const differences = reconciliationDetail?.differences ?? [];
  const differencesByType = useMemo(() => {
    const map = new Map();
    for (const difference of differences) {
      const type = difference.differenceType;
      if (!map.has(type)) map.set(type, []);
      map.get(type).push(difference);
    }
    return map;
  }, [differences]);

  const differenceTypes = useMemo(
    () =>
      [...new Set([...Object.keys(DIFFERENCE_LABELS), ...differencesByType.keys()])].filter(
        (type) => differencesByType.has(type),
      ),
    [differencesByType],
  );

  const visibleDifferences = useMemo(
    () =>
      differenceFilter
        ? differencesByType.get(differenceFilter) ?? []
        : differenceTypes.flatMap((type) => differencesByType.get(type)),
    [differenceFilter, differenceTypes, differencesByType],
  );

  const visibleOpenDifferences = useMemo(
    () => visibleDifferences.filter((item) => item.handleStatus === "OPEN"),
    [visibleDifferences],
  );

  const selectedOpenDifferences = useMemo(
    () => visibleOpenDifferences.filter((item) => selectedDiffIds.has(item.id)),
    [selectedDiffIds, visibleOpenDifferences],
  );

  const allOpenSelected =
    visibleOpenDifferences.length > 0 &&
    selectedOpenDifferences.length === visibleOpenDifferences.length;

  const failedCount = latestGeneratedJobs.filter((job) => job.jobStatus === "FAILED").length;
  const latestDayWithFiles = fileDayIndex?.[0]?.businessDate ?? "";

  const dayStrip = useMemo(() => {
    const list = (fileDayIndex ?? []).map((day) => ({ ...day }));
    if (fileBusinessDate) {
      const fresh = {
        businessDate: fileBusinessDate,
        fileCount: Number(fileTotal) || 0,
        failedCount,
        hasCompletionMarker,
        empty: !Number(fileTotal),
      };
      const selected = list.find((day) => day.businessDate === fileBusinessDate);
      if (selected) Object.assign(selected, fresh);
      else list.push(fresh);
    }
    const sorted = list
      .sort((left, right) => right.businessDate.localeCompare(left.businessDate))
      .slice(0, 12);
    if (
      fileBusinessDate &&
      !sorted.some((day) => day.businessDate === fileBusinessDate) &&
      sorted.length > 0
    ) {
      sorted[sorted.length - 1] = {
        businessDate: fileBusinessDate,
        fileCount: Number(fileTotal) || 0,
        failedCount,
        hasCompletionMarker,
        empty: !Number(fileTotal),
      };
    }
    return sorted;
  }, [fileDayIndex, fileBusinessDate, fileTotal, failedCount, hasCompletionMarker]);

  // 切换日期时重置部分临时筛选
  useEffect(() => {
    setShowFileHistory(false);
    setSelectedChannelFilter("");
    setExternalProbe({ loading: false, status: null, total: null, error: "", checkedAt: "" });
  }, [fileBusinessDate]);

  // 切换差异运行时重置抽屉内部状态
  useEffect(() => {
    setDifferenceFilter("");
    setSelectedDiffIds(new Set());
    setSourceRequest(null);
    setSourceError("");
    setSourceBillId(null);
  }, [differenceRun?.id, dayEndRunId]);

  // 切换文件详情时同步内联推送调试面板的默认值，并关闭旧的嵌套报文抽屉
  useEffect(() => {
    nestedMsgRequestIdRef.current += 1;
    setNestedMsgState({ open: false, loading: false, detail: null, error: "" });
    if (!fileDetail?.job) return;
    const ch = extractChannelFromFileName(fileDetail.job.fileName);
    setPushTarget(ch || "EXTERNAL");
    setPushReason("联调文件推送");
    setSimulateFailure(false);
  }, [fileDetail?.job?.id, fileDetail?.job?.fileName]);

  // Esc 关闭上传弹层或单文件生成弹层（捕获阶段阻断底层抽屉并锁定背景滚动）
  useEffect(() => {
    if (!uploadModalOpen && !singleGenOpen) return undefined;
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKeyDown = (event) => {
      if (event.key !== "Escape") return;
      event.preventDefault();
      event.stopPropagation();
      if (fileOperationLoading) return;
      if (uploadModalOpen) setUploadModalOpen(false);
      if (singleGenOpen) setSingleGenOpen(false);
    };
    document.addEventListener("keydown", onKeyDown, true);
    return () => {
      document.removeEventListener("keydown", onKeyDown, true);
      document.body.style.overflow = previousOverflow;
    };
  }, [fileOperationLoading, singleGenOpen, uploadModalOpen]);

  // 查询差异本地来源
  useEffect(() => {
    if (!sourceRequest || sourceRequest.runId !== differenceRun?.id) return undefined;
    const controller = new AbortController();
    const { runId, differenceId } = sourceRequest;
    fetch(`/api/reconciliations/${runId}/differences/${differenceId}/source`, {
      signal: controller.signal,
    })
      .then((response) => {
        if (response.status === 404) {
          throw new Error("未找到与该差异业务键精确匹配的本地报文或票据。");
        }
        if (!response.ok) {
          throw new Error(`来源记录加载失败（HTTP ${response.status}）`);
        }
        return response.json();
      })
      .then((source) => {
        if (controller.signal.aborted) return;
        if (source.messageInstanceId) onOpenMessage(source.messageInstanceId);
        if (source.billId) setSourceBillId(source.billId);
        setSourceRequest(null);
      })
      .catch((error) => {
        if (controller.signal.aborted) return;
        setSourceError(`业务键 ${sourceRequest.businessKey}：${error.message}`);
        setSourceRequest(null);
      });
    return () => controller.abort();
  }, [differenceRun?.id, onOpenMessage, sourceRequest]);

  // 在文件结构化预览里点击 33 位 MsgId，直接用覆盖式嵌套抽屉打开报文详情
  const openMessageByMsgId = async (messageId) => {
    const requestId = ++nestedMsgRequestIdRef.current;
    setNestedMsgState({ open: true, loading: true, detail: null, error: "" });
    try {
      const searchRes = await fetch(
        `/api/messages/page?messageId=${encodeURIComponent(messageId)}&size=1`,
      );
      if (!searchRes.ok) throw new Error(`查询报文失败（HTTP ${searchRes.status}）`);
      const page = await searchRes.json();
      const hit = page?.items?.[0];
      if (!hit?.id) {
        throw new Error(`本地报文库未找到标识为 ${messageId} 的记录`);
      }
      const detailRes = await fetch(`/api/messages/${hit.id}`);
      if (!detailRes.ok) throw new Error(`加载报文详情失败（HTTP ${detailRes.status}）`);
      const detail = await detailRes.json();
      if (nestedMsgRequestIdRef.current !== requestId) return;
      setNestedMsgState({ open: true, loading: false, detail, error: "" });
    } catch (error) {
      if (nestedMsgRequestIdRef.current !== requestId) return;
      setNestedMsgState({
        open: true,
        loading: false,
        detail: null,
        error: error.message || "报文详情加载失败",
      });
    }
  };

  // 上传文件选择 / 拖入处理
  const handleSelectUploadFile = (file) => {
    if (!file) return;
    setPickedFile(file);
    const detected = detectFileTypeFromName(file.name);
    setAutoDetectedType(detected);
    if (detected && detected !== "COMPLETION_MARKER") {
      setUploadFileType(detected);
    }
  };

  const uploadDetectedChannel = pickedFile
    ? extractChannelFromFileName(pickedFile.name)
    : "";
  const uploadTypeMeta = FILE_TYPE_META[uploadFileType];
  const uploadReconSupported = Boolean(uploadTypeMeta?.reconSupported);
  const uploadLocalMatch = useMemo(() => {
    if (!pickedFile || !uploadFileType) return null;
    const candidates = latestGeneratedJobs.filter(
      (job) => job.fileType === uploadFileType && job.artifactId,
    );
    if (uploadDetectedChannel) {
      return (
        candidates.find(
          (job) => extractChannelFromFileName(job.fileName) === uploadDetectedChannel,
        ) ?? null
      );
    }
    return candidates[0] ?? null;
  }, [latestGeneratedJobs, pickedFile, uploadDetectedChannel, uploadFileType]);

  const submitUpload = async () => {
    if (!pickedFile || !uploadReconSupported) return;
    const run = await importReconciliationFile(pickedFile, uploadFileType);
    if (run) {
      setUploadModalOpen(false);
      setPickedFile(null);
      setAutoDetectedType("");
      setActiveTab("recons");
    }
  };

  const probeExternalApi = async () => {
    if (!fileBusinessDate) return;
    const requestId = ++externalProbeRequestIdRef.current;
    setExternalProbe({ loading: true, status: null, total: null, error: "", checkedAt: "" });
    try {
      const response = await fetch(
        `/api/external/files?businessDate=${encodeURIComponent(fileBusinessDate)}`,
      );
      const body = await response.json();
      if (!response.ok) {
        throw new Error(body?.message || `HTTP ${response.status}`);
      }
      if (externalProbeRequestIdRef.current !== requestId) return;
      setExternalProbe({
        loading: false,
        status: response.status,
        total: Number(body?.total ?? body?.files?.length ?? 0),
        error: "",
        checkedAt: new Date().toLocaleTimeString("zh-CN", { hour12: false }),
      });
    } catch (error) {
      if (externalProbeRequestIdRef.current !== requestId) return;
      setExternalProbe({
        loading: false,
        status: "ERR",
        total: null,
        error: error.message || "请求失败",
        checkedAt: new Date().toLocaleTimeString("zh-CN", { hour12: false }),
      });
    }
  };

  const shiftFileDate = (days) => {
    if (!fileBusinessDate) return;
    selectFileBusinessDate(shiftIsoDate(fileBusinessDate, days));
  };

  const fileDateReady = Boolean(fileBusinessDate);
  const isCurrentBusinessDate =
    Boolean(currentBusinessDate) && fileBusinessDate === currentBusinessDate;

  const origin =
    typeof window !== "undefined" && window.location?.origin
      ? window.location.origin
      : "http://localhost:8080";
  const sampleExternalJob = externalAvailableJobs[0] ?? null;
  const sampleExternalChannel = sampleExternalJob
    ? extractChannelFromFileName(sampleExternalJob.fileName) || "EXTERNAL"
    : "EXTERNAL";
  const listCurlCmd = `curl -s "${origin}/api/external/files?businessDate=${
    fileBusinessDate || "YYYY-MM-DD"
  }"`;
  const downloadCurlCmd = sampleExternalJob
    ? `curl -OJ "${origin}/api/external/files/${sampleExternalJob.id}/download?targetParticipant=${sampleExternalChannel}"`
    : `curl -OJ "${origin}/api/external/files/{jobId}/download?targetParticipant=EXTERNAL"`;

  return (
    <section className="panel reconciliation-panel">
      {dayEndRunId ? (
        <DayEndFileSet
          key={dayEndRunId}
          runId={dayEndRunId}
          onOpenFile={loadFileDetail}
        />
      ) : (
        <>
          {/* 1. 顶部标题、日期游标与核心操作 */}
          <div className="panel-title recon-page-header">
            <div>
              <div className="recon-title-row">
                <h2>对账与批量文件</h2>
                <span
                  className={
                    hasCompletionMarker
                      ? "recon-marker-badge is-ready"
                      : "recon-marker-badge is-missing"
                  }
                >
                  {hasCompletionMarker
                    ? "完成标记已就绪"
                    : latestGeneratedJobs.length === 0
                      ? "当日未生成文件"
                      : "缺少完成标记"}
                </span>
              </div>
              <p>
                按业务日期与渠道查看 CPES 六类日终文件、解析预览字段、上传外部文件并核对字段级差异。
              </p>
            </div>
            <div className="recon-header-actions">
              <button
                type="button"
                className="ghost recon-upload-trigger"
                data-guide="files-upload"
                disabled={fileOperationLoading || !fileDateReady}
                onClick={() => {
                  setPickedFile(null);
                  setAutoDetectedType("");
                  setUploadFileType(
                    FILE_TYPE_META[fileGenerate.fileType]?.reconSupported
                      ? fileGenerate.fileType
                      : "MESSAGE_RECONCILIATION",
                  );
                  setUploadModalOpen(true);
                }}
              >
                上传外部对账文件
              </button>
              <button
                type="button"
                data-guide="files-generate"
                disabled={fileOperationLoading || !fileDateReady}
                onClick={generateDailyFileSet}
              >
                {fileOperationLoading ? "处理中…" : "生成全部日终文件"}
              </button>
            </div>
          </div>

          {/* 2. 业务日期导航与最近有文件日期条 */}
          <div className="file-day-nav">
            <span className="file-day-label">业务日期</span>
            <div className="file-day-cursor">
              <button
                type="button"
                className="file-day-arrow"
                aria-label="前一天"
                disabled={!fileDateReady}
                onClick={() => shiftFileDate(-1)}
              >
                ‹
              </button>
              <div className="file-day-picker">
                <DatePicker
                  variant="inline"
                  value={fileBusinessDate}
                  clearable={false}
                  ariaLabel="业务日期"
                  onChange={(nextDate) => selectFileBusinessDate(nextDate)}
                />
                <span className="file-day-weekday">
                  {weekdayOf(fileBusinessDate)}
                </span>
              </div>
              <button
                type="button"
                className="file-day-arrow"
                aria-label="后一天"
                disabled={!fileDateReady}
                onClick={() => shiftFileDate(1)}
              >
                ›
              </button>
              <button
                type="button"
                className="ghost"
                disabled={!currentBusinessDate || isCurrentBusinessDate}
                onClick={() => selectFileBusinessDate(currentBusinessDate)}
              >
                当前业务日
              </button>
              {latestDayWithFiles && latestDayWithFiles !== fileBusinessDate && (
                <button
                  type="button"
                  className="link-button file-day-latest"
                  onClick={() => selectFileBusinessDate(latestDayWithFiles)}
                >
                  最近有文件 {latestDayWithFiles}
                </button>
              )}
            </div>
          </div>

          <div
            className="file-day-strip"
            role="tablist"
            aria-label="最近有文件的业务日期"
            data-guide="files-dates"
          >
            {dayStrip.map((day) => {
              const active = day.businessDate === fileBusinessDate;
              const empty = !day.fileCount;
              return (
                <button
                  key={day.businessDate}
                  type="button"
                  role="tab"
                  aria-selected={active}
                  className={[
                    "file-day-chip",
                    active ? "active" : "",
                    empty ? "is-empty" : "",
                    day.failedCount ? "has-failures" : "",
                  ]
                    .filter(Boolean)
                    .join(" ")}
                  title={`${day.businessDate} · ${
                    empty ? "无文件" : `${day.fileCount} 个文件任务`
                  }${day.failedCount ? ` · ${day.failedCount} 个失败` : ""}`}
                  onClick={() => selectFileBusinessDate(day.businessDate)}
                >
                  <span className="file-day-chip-date">
                    {shortDateOf(day.businessDate)}
                  </span>
                  <small>{weekdayOf(day.businessDate)}</small>
                  <b>
                    {empty ? "无文件" : `${day.fileCount} 项`}
                    {day.hasCompletionMarker && !day.failedCount && (
                      <span className="file-day-chip-ok" title="含完成标记">
                        {" "}
                        ●
                      </span>
                    )}
                  </b>
                  {day.failedCount > 0 && <em>{day.failedCount} 失败</em>}
                </button>
              );
            })}
          </div>

          {/* 3. 六类文件 + 完成标记 完备度矩阵（点击卡片直接筛选） */}
          <div className="file-completeness-section">
            <div className="file-completeness-head">
              <div>
                <strong>当日文件集完备度</strong>
                <span>
                  {fileBusinessDate || "—"} {weekdayOf(fileBusinessDate)} · 点击卡片按类型筛选，再点取消
                </span>
              </div>
              {selectedTypeFilter && (
                <button
                  type="button"
                  className="link-button"
                  onClick={() => setSelectedTypeFilter("")}
                >
                  清除类型筛选
                </button>
              )}
            </div>
            <div className="file-completeness-grid">
              {completenessCards.map((card) => {
                const active = selectedTypeFilter === card.type;
                return (
                  <button
                    key={card.type}
                    type="button"
                    className={[
                      "file-completeness-card",
                      `is-${card.status}`,
                      active ? "active" : "",
                    ]
                      .filter(Boolean)
                      .join(" ")}
                    aria-pressed={active}
                    onClick={() => {
                      setSelectedTypeFilter((cur) => (cur === card.type ? "" : card.type));
                      if (activeTab !== "files") setActiveTab("files");
                    }}
                  >
                    <div className="file-completeness-top">
                      <span className="file-completeness-name">{card.label}</span>
                      <span className={`file-completeness-dot is-${card.status}`} />
                    </div>
                    <span className="file-completeness-spec">{card.specRef}</span>
                    <div className="file-completeness-foot">
                      <span>
                        {card.status === "ready"
                          ? card.type === "COMPLETION_MARKER"
                            ? "已就绪"
                            : card.channelCount > 0
                              ? `${card.channelCount} 渠道`
                              : `${card.jobsCount} 份`
                          : card.status === "failed"
                            ? `${card.failed} 失败`
                            : card.status === "optional"
                              ? "当日无数据"
                              : "未生成"}
                      </span>
                      {card.type !== "COMPLETION_MARKER" && (
                        <span className="mono">{card.totalRecords} 条</span>
                      )}
                    </div>
                  </button>
                );
              })}
            </div>
          </div>

          {/* 4. 主工作区三标签页切换 */}
          <div className="recon-workspace-tabs" role="tablist" aria-label="对账与文件视图切换">
            <div className="recon-tab-group">
              <button
                type="button"
                role="tab"
                aria-selected={activeTab === "files"}
                className={activeTab === "files" ? "recon-tab active" : "recon-tab"}
                onClick={() => setActiveTab("files")}
              >
                日终文件
                <span className="recon-tab-badge">{latestGeneratedJobs.length}</span>
              </button>
              <button
                type="button"
                role="tab"
                data-guide="reconciliation-tab"
                aria-selected={activeTab === "recons"}
                className={activeTab === "recons" ? "recon-tab active" : "recon-tab"}
                onClick={() => setActiveTab("recons")}
              >
                对账运行
                <span className="recon-tab-badge">{reconciliationTotal}</span>
              </button>
              <button
                type="button"
                role="tab"
                data-guide="files-external-api"
                aria-selected={activeTab === "api"}
                className={activeTab === "api" ? "recon-tab active" : "recon-tab"}
                onClick={() => setActiveTab("api")}
              >
                外部拉取联调
                <span className="recon-tab-badge">{externalAvailableJobs.length}</span>
              </button>
            </div>
            <div className="recon-tab-actions">
              {activeTab === "files" && (
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading || !fileDateReady}
                  onClick={() => setSingleGenOpen(true)}
                >
                  + 手动生成单文件
                </button>
              )}
            </div>
          </div>

          {/* ==================== TAB 1：日终文件 ==================== */}
          {activeTab === "files" && (
            <div className="recon-tab-panel">
              <div className="file-filter-toolbar">
                <div className="file-channel-pills" role="group" aria-label="按渠道筛选">
                  <button
                    type="button"
                    className={!selectedChannelFilter ? "channel-pill active" : "channel-pill"}
                    onClick={() => setSelectedChannelFilter("")}
                  >
                    全部渠道
                  </button>
                  {availableChannels.map((channel) => (
                    <button
                      key={channel}
                      type="button"
                      className={
                        selectedChannelFilter === channel
                          ? "channel-pill active"
                          : "channel-pill"
                      }
                      onClick={() =>
                        setSelectedChannelFilter((cur) => (cur === channel ? "" : channel))
                      }
                    >
                      {channel}
                    </button>
                  ))}
                </div>

                <div className="file-filter-checks">
                  <label className="file-check-toggle">
                    <input
                      type="checkbox"
                      checked={onlyNonEmpty}
                      onChange={(event) => setOnlyNonEmpty(event.target.checked)}
                    />
                    仅看有记录 (&gt;0)
                  </label>
                  {importJobCount > 0 && (
                    <label className="file-check-toggle">
                      <input
                        type="checkbox"
                        checked={includeImports}
                        onChange={(event) => setIncludeImports(event.target.checked)}
                      />
                      含外部导入 ({importJobCount})
                    </label>
                  )}
                  {historyCount > 0 && (
                    <label className="file-check-toggle">
                      <input
                        type="checkbox"
                        checked={showFileHistory}
                        onChange={(event) => setShowFileHistory(event.target.checked)}
                      />
                      历史版本 ({historyCount})
                    </label>
                  )}
                  <input
                    type="search"
                    className="file-search-input"
                    value={fileSearch}
                    onChange={(event) => setFileSearch(event.target.value)}
                    placeholder="搜文件名 / 渠道号…"
                    aria-label="筛选文件名或渠道号"
                  />
                </div>
              </div>

              {!fileDetail?.job && displayRows.length > 0 && (
                <div className="recon-detail-hint-wrap">
                  <DetailHint label="文件详情、结构化内容预览与传输调试" />
                </div>
              )}

              {fileJobs.length === 0 ? (
                <div className="file-day-empty">
                  <strong>{fileBusinessDate || "当前业务日期"} 暂无日终文件</strong>
                  <p>
                    日终批处理完成后会自动生成六类文件；也可以直接点击「生成全部日终文件」，或上传外部对账文件发起对账。
                  </p>
                  <div className="file-day-empty-actions">
                    <button
                      type="button"
                      disabled={fileOperationLoading || !fileDateReady}
                      onClick={generateDailyFileSet}
                    >
                      生成全部日终文件
                    </button>
                    {latestDayWithFiles && latestDayWithFiles !== fileBusinessDate && (
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => selectFileBusinessDate(latestDayWithFiles)}
                      >
                        查看最近有文件的 {latestDayWithFiles}
                      </button>
                    )}
                  </div>
                </div>
              ) : displayRows.length === 0 ? (
                <div className="file-day-empty">
                  <strong>当前筛选条件下没有匹配文件</strong>
                  <p>可以取消“仅看有记录”或清空类型/渠道筛选后查看当日全部文件。</p>
                  <div className="file-day-empty-actions">
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        setSelectedTypeFilter("");
                        setSelectedChannelFilter("");
                        setOnlyNonEmpty(false);
                        setFileSearch("");
                      }}
                    >
                      重置文件筛选
                    </button>
                  </div>
                </div>
              ) : (
                <div className="table-wrap file-day-table" data-scroll-key="reconciliation">
                  <table>
                    <thead>
                      <tr>
                        <th>文件类型</th>
                        <th>渠道</th>
                        <th>文件名</th>
                        <th>来源</th>
                        <th>状态</th>
                        <th>记录数</th>
                        <th>大小</th>
                        <th>生成时间</th>
                        <th>操作</th>
                      </tr>
                    </thead>
                    <tbody>
                      {displayRows.map((job) => {
                        const isLatest = currentIds.has(job.id);
                        const channel = extractChannelFromFileName(job.fileName);
                        const rowKey = `file:${job.id}`;
                        const isSelected = fileDetail?.job?.id === job.id;
                        const isReturned = highlightedRowKey === rowKey;
                        const runModeLabel =
                          FILE_RUN_MODE_LABELS[job.runMode] ?? job.runMode ?? "-";
                        return (
                          <tr
                            key={job.id}
                            data-row-key={rowKey}
                            className={[
                              "clickable-row",
                              isLatest ? "" : "file-history-row",
                              isSelected ? "selected" : "",
                              isReturned ? "is-returned" : "",
                            ]
                              .filter(Boolean)
                              .join(" ")}
                            onClick={() => loadFileDetail(job.id)}
                          >
                            <td>
                              <div className="file-type-cell-main">
                                {FILE_TYPE_LABELS[job.fileType] ?? job.fileType}
                                {!isLatest && (
                                  <em className="file-version-tag">
                                    历史 v{job.sequenceNo ?? 1}
                                  </em>
                                )}
                              </div>
                              <small className="file-type-cell-sub">
                                {FILE_TYPE_META[job.fileType]?.specRef ||
                                  job.specificationRef ||
                                  job.formatVersion}{" "}
                                · #{job.id}
                              </small>
                            </td>
                            <td className="mono">{channel || "—"}</td>
                            <td className="mono file-name-full" title={job.fileName}>
                              <FileNameWithChannel fileName={job.fileName} />
                            </td>
                            <td>
                              <span
                                className={`file-source-pill is-${String(
                                  job.runMode || "batch",
                                ).toLowerCase()}`}
                              >
                                {runModeLabel}
                              </span>
                            </td>
                            <td>
                              <StatusPill
                                value={job.jobStatus}
                                labels={FILE_STATUS_LABELS}
                              />
                            </td>
                            <td
                              className={
                                Number(job.recordCount) === 0
                                  ? "mono file-zero-num"
                                  : "mono"
                              }
                            >
                              {job.recordCount ?? "-"}
                            </td>
                            <td
                              className="mono"
                              title={
                                job.byteSize !== null && job.byteSize !== undefined
                                  ? `${job.byteSize} 字节`
                                  : undefined
                              }
                            >
                              {formatFileBytes(job.byteSize)}
                            </td>
                            <TimeCell value={job.generatedAt} />
                            <td onClick={(event) => event.stopPropagation()}>
                              <div className="operation-group compact-actions">
                                <button
                                  type="button"
                                  className="file-action-primary"
                                  onClick={() => loadFileDetail(job.id)}
                                >
                                  预览
                                </button>
                                {job.artifactId && job.runMode !== "IMPORT" && (
                                  <a
                                    className="ghost button-link"
                                    href={`/api/files/${job.id}/download`}
                                  >
                                    下载
                                  </a>
                                )}
                                {job.fileType !== "COMPLETION_MARKER" &&
                                  job.runMode !== "IMPORT" && (
                                    <button
                                      type="button"
                                      className="ghost"
                                      disabled={fileOperationLoading}
                                      onClick={() => retryFile(job)}
                                    >
                                      重生成
                                    </button>
                                  )}
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              )}
              {Number(fileTotal) > fileJobs.length && (
                <p className="file-day-hint">
                  当日任务共 {fileTotal} 条，当前已加载最近 {fileJobs.length} 条。
                </p>
              )}
            </div>
          )}

          {/* ==================== TAB 2：对账运行 ==================== */}
          {activeTab === "recons" && (
            <div className="recon-tab-panel">
              <div className="file-filter-toolbar">
                <div className="file-channel-pills" role="group" aria-label="按对账状态筛选">
                  {RECON_STATUS_FILTER_OPTIONS.map((opt) => {
                    const active = (reconciliationFilters.reconStatus || "") === opt.value;
                    return (
                      <button
                        key={opt.value || "all"}
                        type="button"
                        className={active ? "channel-pill active" : "channel-pill"}
                        onClick={() => {
                          setReconciliationFilters((current) => ({
                            ...current,
                            reconStatus: opt.value,
                          }));
                          setReconciliationPage(0);
                        }}
                      >
                        {opt.label}
                      </button>
                    );
                  })}
                </div>
                <span className="file-day-count">{reconciliationTotal} 场对账</span>
              </div>

              {!differenceRun && reconciliationRuns.length > 0 && (
                <div className="recon-detail-hint-wrap">
                  <DetailHint label="字段级 Diff 差异明细与批量处理" />
                </div>
              )}

              <div className="table-wrap">
                <table>
                  <thead>
                    <tr>
                      <th>运行</th>
                      <th>对账类型 / 渠道</th>
                      <th>外部文件</th>
                      <th>状态</th>
                      <th>本地 / 外部</th>
                      <th>差异</th>
                      <th>完成时间</th>
                      <th>操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    {reconciliationRuns.map((run) => {
                      const runChannel = extractChannelFromFileName(run.externalFileName);
                      const isSelected = differenceRun?.id === run.id;
                      return (
                        <tr
                          key={run.id}
                          className={isSelected ? "clickable-row selected" : "clickable-row"}
                          onClick={() => loadReconciliationDetail(run.id)}
                        >
                          <td className="mono">#{run.id}</td>
                          <td>
                            <div className="file-type-cell-main">
                              {FILE_TYPE_LABELS[run.reconType] ?? run.reconType ?? "-"}
                            </div>
                            <small className="file-type-cell-sub mono">
                              {run.businessDate}
                              {runChannel ? ` · 渠道 ${runChannel}` : ""}
                            </small>
                          </td>
                          <td className="mono file-name-full">
                            <FileNameWithChannel fileName={run.externalFileName} />
                            {run.errorMessage && (
                              <small className="recon-row-error">{run.errorMessage}</small>
                            )}
                          </td>
                          <td>
                            <StatusPill
                              value={run.reconStatus}
                              labels={RECON_STATUS_LABELS}
                            />
                          </td>
                          <td className="mono">
                            {run.localRecordCount ?? 0} / {run.externalRecordCount ?? 0}
                          </td>
                          <td className="mono">
                            <span
                              className={
                                Number(run.differenceCount) > 0
                                  ? "recon-diff-count-warn"
                                  : ""
                              }
                            >
                              {run.differenceCount ?? 0}
                            </span>
                          </td>
                          <TimeCell value={run.finishedAt} />
                          <td onClick={(event) => event.stopPropagation()}>
                            <div className="operation-group compact-actions">
                              <button
                                type="button"
                                className="file-action-primary"
                                onClick={() => loadReconciliationDetail(run.id)}
                              >
                                {Number(run.differenceCount) > 0 ? "查看 Diff" : "详情"}
                              </button>
                              <button
                                type="button"
                                className="ghost"
                                disabled={fileOperationLoading}
                                onClick={() => rerunReconciliation(run)}
                              >
                                重新对账
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                    {reconciliationRuns.length === 0 && (
                      <tr>
                        <td colSpan="8" className="empty">
                          {reconciliationFilters?.reconStatus
                            ? "当前筛选条件下暂无对账运行；可切换上方状态筛选或点击「全部状态」。"
                            : "该业务日期暂无对账运行；点击右上角「上传外部对账文件」后会自动识别并生成对账记录。"}
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
              <PaginationBar
                total={reconciliationTotal}
                page={reconciliationPage}
                pageSize={reconciliationPageSize}
                onPageChange={setReconciliationPage}
                onPageSizeChange={(size) => {
                  setReconciliationPageSize(size);
                  setReconciliationPage(0);
                }}
              />
            </div>
          )}

          {/* ==================== TAB 3：外部拉取联调助手 ==================== */}
          {activeTab === "api" && (
            <div className="recon-tab-panel recon-api-panel">
              <div className="recon-api-grid">
                <div className="recon-api-card">
                  <div className="recon-api-card-head">
                    <h3>1. 查询当日可拉取文件清单</h3>
                    <div className="operation-group compact-actions">
                      <button
                        type="button"
                        className="ghost"
                        disabled={externalProbe.loading || !fileDateReady}
                        onClick={probeExternalApi}
                      >
                        {externalProbe.loading ? "验证中…" : "测试拉取接口"}
                      </button>
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => copyToClipboard(listCurlCmd, "已复制清单 curl")}
                      >
                        复制 curl
                      </button>
                    </div>
                  </div>
                  <p>
                    面向对接票据系统的只读清单接口（<code>ExternalFileController</code>），返回当日全部 <code>AVAILABLE</code> 产物与下载路径。
                  </p>
                  <pre className="recon-code-box mono">{listCurlCmd}</pre>
                  {externalProbe.status && (
                    <p
                      className={
                        externalProbe.error
                          ? "recon-probe-result is-error"
                          : "recon-probe-result is-ok"
                      }
                    >
                      {externalProbe.error
                        ? `接口验证失败（${externalProbe.checkedAt}）：${externalProbe.error}`
                        : `HTTP ${externalProbe.status} · 返回 ${externalProbe.total} 个可拉取文件（${externalProbe.checkedAt}）`}
                    </p>
                  )}
                </div>

                <div className="recon-api-card">
                  <div className="recon-api-card-head">
                    <h3>2. 下载文件原始字节并记录审计</h3>
                    <div className="operation-group compact-actions">
                      <button
                        type="button"
                        className="ghost"
                        onClick={() => copyToClipboard(downloadCurlCmd, "已复制下载 curl")}
                      >
                        复制 curl
                      </button>
                    </div>
                  </div>
                  <p>
                    返回原始字节流（保留 ESC 0x1B 分隔符、TAR 打包结构及 0 字节 <code>_SUC.chk</code>），落盘后可与下方 SHA-256 逐一比对。
                  </p>
                  <pre className="recon-code-box mono">{downloadCurlCmd}</pre>
                </div>
              </div>

              <div className="recon-manifest-box">
                <div className="recon-manifest-head">
                  <div>
                    <h3>当日可拉取文件 SHA-256 校验清单</h3>
                    <p>
                      {fileBusinessDate || "—"} 共 {externalAvailableJobs.length} 个可下载产物
                    </p>
                  </div>
                  {externalAvailableJobs.length > 0 && (
                    <button
                      type="button"
                      className="ghost"
                      onClick={() => {
                        const payload = {
                          businessDate: fileBusinessDate,
                          total: externalAvailableJobs.length,
                          files: externalAvailableJobs.map((job) => ({
                            id: job.id,
                            fileType: job.fileType,
                            fileName: job.fileName,
                            byteSize: job.byteSize,
                            recordCount: job.recordCount,
                            contentSha256: job.contentSha256,
                            downloadUrl: `/api/external/files/${job.id}/download`,
                          })),
                        };
                        copyToClipboard(
                          JSON.stringify(payload, null, 2),
                          "已复制 JSON 校验清单",
                        );
                      }}
                    >
                      复制 JSON 清单
                    </button>
                  )}
                </div>
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>任务</th>
                        <th>文件名</th>
                        <th>大小</th>
                        <th>SHA-256（点击复制）</th>
                        <th>快捷命令</th>
                      </tr>
                    </thead>
                    <tbody>
                      {externalAvailableJobs.map((job) => {
                        const ch =
                          extractChannelFromFileName(job.fileName) || "EXTERNAL";
                        const cmd = `curl -OJ "${origin}/api/external/files/${job.id}/download?targetParticipant=${ch}"`;
                        return (
                          <tr key={job.id}>
                            <td className="mono">#{job.id}</td>
                            <td className="mono file-name-full">
                              <FileNameWithChannel fileName={job.fileName} />
                            </td>
                            <td className="mono" title={`${job.byteSize ?? 0} 字节`}>
                              {formatFileBytes(job.byteSize)}
                            </td>
                            <td className="mono">
                              {job.contentSha256 ? (
                                <button
                                  type="button"
                                  className="link-button mono"
                                  title={job.contentSha256}
                                  onClick={() =>
                                    copyToClipboard(
                                      job.contentSha256,
                                      `已复制 #${job.id} 的 SHA-256`,
                                    )
                                  }
                                >
                                  {job.contentSha256.slice(0, 24)}…
                                </button>
                              ) : (
                                "-"
                              )}
                            </td>
                            <td>
                              <div className="operation-group compact-actions">
                                <button
                                  type="button"
                                  className="ghost"
                                  onClick={() =>
                                    copyToClipboard(cmd, `已复制 #${job.id} 下载 curl`)
                                  }
                                >
                                  复制 curl
                                </button>
                                <a
                                  className="ghost button-link"
                                  href={`/api/external/files/${job.id}/download?targetParticipant=${encodeURIComponent(
                                    ch,
                                  )}`}
                                >
                                  下载
                                </a>
                              </div>
                            </td>
                          </tr>
                        );
                      })}
                      {externalAvailableJobs.length === 0 && (
                        <tr>
                          <td colSpan="5" className="empty">
                            当前业务日期尚无可拉取的日终文件产物。
                          </td>
                        </tr>
                      )}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>
          )}
        </>
      )}

      {/* ==================== 抽屉 1：文件详情 + 结构化内容预览 + 推送调试 ==================== */}
      {fileDetail?.job && (
        <SideDrawer
          open
          wide
          title={`${
            FILE_TYPE_LABELS[fileDetail.job.fileType] ?? fileDetail.job.fileType
          } · 任务 #${fileDetail.job.id}`}
          subtitle={fileDetail.job.fileName ?? "尚未生成产物"}
          hint="左侧列表仍可继续点击切换文件；点击预览表中的票据包号或报文标识可直接联动查看"
          resetKey={fileDetail.job.id}
          onClose={() => {
            setNestedMsgState({ open: false, loading: false, detail: null, error: "" });
            setFileDetail(null);
          }}
        >
          <div className="file-metadata-cards">
            <div className="file-meta-card">
              <span>规范 / 来源</span>
              <strong>
                {FILE_TYPE_META[fileDetail.job.fileType]?.specRef ||
                  fileDetail.job.formatVersion}{" "}
                ·{" "}
                {FILE_RUN_MODE_LABELS[fileDetail.job.runMode] ??
                  fileDetail.job.runMode ??
                  "-"}
              </strong>
            </div>
            <div className="file-meta-card">
              <span>记录数 / 大小</span>
              <strong
                className="mono"
                title={
                  fileDetail.job.byteSize !== null &&
                  fileDetail.job.byteSize !== undefined
                    ? `${fileDetail.job.byteSize} 字节`
                    : undefined
                }
              >
                {fileDetail.job.recordCount ?? "-"} 条 ·{" "}
                {formatFileBytes(fileDetail.job.byteSize)}
              </strong>
            </div>
            <div className="file-meta-card">
              <span>生成时间</span>
              <strong className="mono">{formatTime(fileDetail.job.generatedAt)}</strong>
            </div>
            <div className="file-meta-card">
              <span>SHA-256 摘要</span>
              <strong className="mono">
                {fileDetail.job.contentSha256 ? (
                  <button
                    type="button"
                    className="link-button mono"
                    title={fileDetail.job.contentSha256}
                    onClick={() =>
                      copyToClipboard(fileDetail.job.contentSha256, "已复制 SHA-256")
                    }
                  >
                    {fileDetail.job.contentSha256.slice(0, 16)}…（复制）
                  </button>
                ) : (
                  "-"
                )}
              </strong>
            </div>
          </div>

          {fileDetail.job.errorMessage && (
            <p className="form-error" role="alert">
              错误详情：{fileDetail.job.errorMessage}
            </p>
          )}

          <FileContentPreview
            jobId={fileDetail.job.id}
            fileType={fileDetail.job.fileType}
            downloadable={Boolean(
              fileDetail.job.artifactId && fileDetail.job.runMode !== "IMPORT",
            )}
            onOpenBill={onOpenBill}
            onOpenMessageById={openMessageByMsgId}
          />

          {/* 传输调试与运维面板（暴露 simulateFailure 开关） */}
          {fileDetail.job.artifactId && (
            <section className="file-transfer-debug" aria-label="传输调试与重生成">
              <div className="file-transfer-debug-head">
                <h3>传输调试与重生成</h3>
                <span>支持勾选“模拟传输失败”验证下游重传链路</span>
              </div>
              <div className="file-transfer-debug-form">
                <label>
                  <span>接收渠道 / 机构</span>
                  <input
                    type="text"
                    className="mono"
                    value={pushTarget}
                    onChange={(event) => setPushTarget(event.target.value)}
                    placeholder="如 100596 或 EXTERNAL"
                  />
                </label>
                <label className="file-transfer-reason-field">
                  <span>操作原因</span>
                  <input
                    type="text"
                    value={pushReason}
                    onChange={(event) => setPushReason(event.target.value)}
                    placeholder="联调文件推送"
                  />
                </label>
                <label className="file-simulate-fail-check">
                  <input
                    type="checkbox"
                    checked={simulateFailure}
                    onChange={(event) => setSimulateFailure(event.target.checked)}
                  />
                  模拟传输失败
                </label>
              </div>
              <div className="file-transfer-debug-actions">
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() =>
                    transferFile(fileDetail.job, "PUSH", {
                      targetParticipant: pushTarget,
                      reason: pushReason,
                      simulateFailure,
                    })
                  }
                >
                  推送
                </button>
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() =>
                    transferFile(fileDetail.job, "RETRY", {
                      targetParticipant: pushTarget,
                      reason: pushReason || "前次传输失败后重传",
                      simulateFailure,
                    })
                  }
                >
                  重传
                </button>
                {fileDetail.job.fileType !== "COMPLETION_MARKER" &&
                  fileDetail.job.runMode !== "IMPORT" && (
                    <button
                      type="button"
                      className="ghost"
                      disabled={fileOperationLoading}
                      onClick={() => retryFile(fileDetail.job)}
                    >
                      重新生成新版本
                    </button>
                  )}
              </div>
            </section>
          )}

          <h3>传输与下载历史</h3>
          <div className="timeline">
            {(fileDetail.transfers ?? []).map((transfer) => (
              <div className="timeline-item" key={transfer.id}>
                <span className="timeline-index">{transfer.id}</span>
                <span>
                  <strong>
                    {TRANSFER_TYPE_LABELS[transfer.transferType] ??
                      transfer.transferType}{" "}
                    ·{" "}
                    {TRANSFER_STATUS_LABELS[transfer.transferStatus] ??
                      transfer.transferStatus}
                  </strong>
                  <small>
                    {transfer.targetParticipant ?? "-"} ·{" "}
                    {formatTime(transfer.transferredAt)}
                  </small>
                  <small>{transfer.resultMessage ?? "-"}</small>
                </span>
              </div>
            ))}
            {(fileDetail.transfers ?? []).length === 0 && (
              <p className="empty">尚无下载或传输记录</p>
            )}
          </div>
        </SideDrawer>
      )}

      {/* 嵌套覆盖式报文详情抽屉（点击文件预览中的 MsgId 打开） */}
      <MessageDetailDrawer
        open={nestedMsgState.open}
        nested
        nestedOverlay
        detail={nestedMsgState.detail}
        loading={nestedMsgState.loading}
        error={nestedMsgState.error}
        copyXml={copyXml}
        downloadXml={downloadXml}
        onOpenBill={onOpenBill}
        sourceLabel="来自对账文件记录的报文"
        hint="关闭后返回当前文件预览抽屉"
        onClose={() => {
          nestedMsgRequestIdRef.current += 1;
          setNestedMsgState({ open: false, loading: false, detail: null, error: "" });
        }}
      />

      {/* ==================== 抽屉 2：对账差异 · 字段级并排 Diff 与批量处理 ==================== */}
      {!dayEndRunId && differenceRun && (
        <SideDrawer
          open={!sourceBillId}
          wide
          title={`对账运行 #${differenceRun.id} 差异核对`}
          subtitle={`${FILE_TYPE_LABELS[differenceRun.reconType] ?? differenceRun.reconType} · 本地 ${
            differenceRun.localRecordCount ?? 0
          } 条 · 外部 ${differenceRun.externalRecordCount ?? 0} 条 · 差异 ${
            differenceRun.differenceCount ?? 0
          } 条`}
          hint="差异字段按本地快照 vs 外部文件高亮对比；支持多选批量确认、标记已修正或忽略"
          resetKey={differenceRun.id}
          onClose={() => setReconciliationDetail(null)}
        >
          <div className="diff-drawer-toolbar">
            <div className="diff-drawer-toolbar-left">
              {differenceTypes.length > 0 && (
                <div
                  className="detail-filter-tabs reconciliation-difference-filters"
                  role="group"
                  aria-label="按差异类型筛选"
                >
                  {["", ...differenceTypes].map((type) => (
                    <button
                      key={type || "all"}
                      type="button"
                      className={differenceFilter === type ? "active" : ""}
                      aria-pressed={differenceFilter === type}
                      onClick={() => {
                        setDifferenceFilter(type);
                        setSelectedDiffIds(new Set());
                        setSourceError("");
                        setSourceRequest(null);
                      }}
                    >
                      <span>{type ? DIFFERENCE_LABELS[type] ?? type : "全部"}</span>
                      <b>
                        {type ? differencesByType.get(type).length : differences.length}
                      </b>
                    </button>
                  ))}
                </div>
              )}
            </div>
            <div className="diff-drawer-toolbar-right">
              {visibleDifferences.length > 0 && (
                <label className="file-check-toggle">
                  <input
                    type="checkbox"
                    checked={onlyDiffFields}
                    onChange={(event) => setOnlyDiffFields(event.target.checked)}
                  />
                  仅看差异字段
                </label>
              )}
              <button
                type="button"
                className="ghost"
                disabled={fileOperationLoading}
                onClick={() => rerunReconciliation(differenceRun)}
              >
                重新对账
              </button>
            </div>
          </div>

          {visibleOpenDifferences.length > 0 && (
            <div className="diff-batch-bar">
              <label className="file-check-toggle">
                <input
                  type="checkbox"
                  checked={allOpenSelected}
                  onChange={(event) => {
                    if (event.target.checked) {
                      setSelectedDiffIds(
                        new Set(visibleOpenDifferences.map((item) => item.id)),
                      );
                    } else {
                      setSelectedDiffIds(new Set());
                    }
                  }}
                />
                全选待处理 ({visibleOpenDifferences.length})
              </label>
              <span className="diff-batch-count">
                {selectedOpenDifferences.length > 0
                  ? `已选 ${selectedOpenDifferences.length} 条`
                  : "勾选差异后可一次填写原因批量处理"}
              </span>
              <div className="operation-group compact-actions">
                <button
                  type="button"
                  className="ghost"
                  disabled={
                    fileOperationLoading || selectedOpenDifferences.length === 0
                  }
                  onClick={async () => {
                    const ok = await batchHandleReconciliationDifferences?.(
                      selectedOpenDifferences,
                      "ACKNOWLEDGED",
                    );
                    if (ok) setSelectedDiffIds(new Set());
                  }}
                >
                  批量确认
                </button>
                <button
                  type="button"
                  className="ghost"
                  disabled={
                    fileOperationLoading || selectedOpenDifferences.length === 0
                  }
                  onClick={async () => {
                    const ok = await batchHandleReconciliationDifferences?.(
                      selectedOpenDifferences,
                      "CORRECTED",
                    );
                    if (ok) setSelectedDiffIds(new Set());
                  }}
                >
                  批量已修正
                </button>
                <button
                  type="button"
                  className="ghost"
                  disabled={
                    fileOperationLoading || selectedOpenDifferences.length === 0
                  }
                  onClick={async () => {
                    const ok = await batchHandleReconciliationDifferences?.(
                      selectedOpenDifferences,
                      "IGNORED",
                    );
                    if (ok) setSelectedDiffIds(new Set());
                  }}
                >
                  批量忽略
                </button>
              </div>
            </div>
          )}

          {sourceError && (
            <p className="form-error" role="alert">
              {sourceError}
            </p>
          )}
          {differenceRun.errorMessage && (
            <p className="form-error" role="alert">
              {differenceRun.errorMessage}
            </p>
          )}

          {visibleDifferences.length === 0 ? (
            <p className="empty">
              {differenceRun.reconStatus === "FAILED"
                ? "对账失败，未产生可查看的差异明细。"
                : differenceFilter
                  ? "当前筛选下无差异记录。"
                  : "本次对账完全平账，无差异。"}
            </p>
          ) : (
            <div className="diff-card-list">
              {visibleDifferences.map((difference) => {
                const fieldRows = buildDifferenceFieldRows(
                  differenceRun.reconType,
                  difference,
                );
                const visibleFieldRows =
                  onlyDiffFields &&
                  difference.differenceType === "FIELD_MISMATCH" &&
                  fieldRows.some((row) => row.isDiff)
                    ? fieldRows.filter((row) => row.isDiff)
                    : fieldRows;
                const isOpen = difference.handleStatus === "OPEN";
                const checked = selectedDiffIds.has(difference.id);
                return (
                  <article className="diff-card" key={difference.id}>
                    <header className="diff-card-head">
                      <div className="diff-card-identity">
                        {isOpen && (
                          <input
                            type="checkbox"
                            checked={checked}
                            aria-label={`选择差异 ${difference.businessKey}`}
                            onChange={(event) => {
                              setSelectedDiffIds((current) => {
                                const next = new Set(current);
                                if (event.target.checked) next.add(difference.id);
                                else next.delete(difference.id);
                                return next;
                              });
                            }}
                          />
                        )}
                        <strong className="mono">
                          {difference.businessKey || "（无业务键）"}
                        </strong>
                        <span className="diff-type-badge">
                          {DIFFERENCE_LABELS[difference.differenceType] ??
                            difference.differenceType}
                        </span>
                        <StatusPill
                          value={difference.handleStatus}
                          labels={RECON_STATUS_LABELS}
                        />
                      </div>

                      <div className="diff-card-actions">
                        {difference.businessKey &&
                          difference.differenceType !== "FORMAT_ERROR" && (
                            <button
                              type="button"
                              className="link-button"
                              disabled={Boolean(sourceRequest)}
                              onClick={() => {
                                setSourceError("");
                                setSourceRequest({
                                  runId: differenceRun.id,
                                  differenceId: difference.id,
                                  businessKey: difference.businessKey,
                                });
                              }}
                            >
                              {sourceRequest?.differenceId === difference.id
                                ? "定位中…"
                                : "定位本地来源"}
                            </button>
                          )}
                        {isOpen && (
                          <div className="operation-group compact-actions">
                            <button
                              type="button"
                              className="ghost"
                              disabled={fileOperationLoading}
                              onClick={() =>
                                handleReconciliationDifference(
                                  difference,
                                  "ACKNOWLEDGED",
                                )
                              }
                            >
                              确认
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              disabled={fileOperationLoading}
                              onClick={() =>
                                handleReconciliationDifference(
                                  difference,
                                  "CORRECTED",
                                )
                              }
                            >
                              已修正
                            </button>
                            <button
                              type="button"
                              className="ghost"
                              disabled={fileOperationLoading}
                              onClick={() =>
                                handleReconciliationDifference(difference, "IGNORED")
                              }
                            >
                              忽略
                            </button>
                          </div>
                        )}
                      </div>
                    </header>

                    {difference.handleReason && (
                      <p className="diff-card-reason">
                        处理说明：{difference.handleReason}
                      </p>
                    )}

                    {visibleFieldRows.length > 0 ? (
                      <div className="diff-card-table-wrap">
                        <table className="diff-field-table">
                          <thead>
                            <tr>
                              <th>业务字段</th>
                              <th>本地基准快照</th>
                              <th>外部上传文件</th>
                            </tr>
                          </thead>
                          <tbody>
                            {visibleFieldRows.map((row) => (
                              <tr
                                key={`${difference.id}:${row.key}`}
                                className={row.isDiff ? "is-diff-row" : ""}
                              >
                                <td className="diff-field-label">
                                  <span>{row.label}</span>
                                  <small className="mono">{row.key}</small>
                                </td>
                                <td className="mono">
                                  {row.isDiff ? (
                                    <span className="diff-val-local">
                                      {row.local || "（空 / 缺失）"}
                                    </span>
                                  ) : (
                                    <span>{row.local || "—"}</span>
                                  )}
                                </td>
                                <td className="mono">
                                  {row.isDiff ? (
                                    <span className="diff-val-external">
                                      {row.external || "（空 / 缺失）"}
                                    </span>
                                  ) : (
                                    <span>{row.external || "—"}</span>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    ) : (
                      <div className="diff-raw-fallback mono">
                        <div>本地：{difference.localSummary || "—"}</div>
                        <div>外部：{difference.externalSummary || "—"}</div>
                      </div>
                    )}
                  </article>
                );
              })}
            </div>
          )}
        </SideDrawer>
      )}

      <BillDetailDrawer
        open={Boolean(sourceBillId)}
        billId={sourceBillId}
        nested
        nestedOverlay
        onOpenBill={onOpenBill}
        hint="来自对账差异的票据详情；按 Esc 关闭并返回对账差异抽屉。"
        onClose={() => setSourceBillId(null)}
      />

      {/* ==================== 弹层 1：智能识别上传外部对账文件 ==================== */}
      {uploadModalOpen &&
        createPortal(
          <div
            className="dialog-layer"
            role="dialog"
            aria-modal="true"
            aria-label="上传外部对账文件"
            onMouseDown={(event) => {
              if (event.target === event.currentTarget && !fileOperationLoading) {
                setUploadModalOpen(false);
              }
            }}
          >
            <div className="dialog-card recon-modal-card">
              <div className="recon-modal-head">
                <div>
                  <h3>上传外部对账文件</h3>
                  <p>
                    业务日期 <strong className="mono">{fileBusinessDate}</strong> · 拖入或选择文件后自动识别附录类型与 6 位渠道号。
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() => setUploadModalOpen(false)}
                >
                  关闭
                </button>
              </div>

              <div
                className={
                  uploadDragging ? "recon-dropzone is-dragging" : "recon-dropzone"
                }
                onDragOver={(event) => {
                  event.preventDefault();
                  setUploadDragging(true);
                }}
                onDragLeave={() => setUploadDragging(false)}
                onDrop={(event) => {
                  event.preventDefault();
                  setUploadDragging(false);
                  const dropped = event.dataTransfer?.files?.[0];
                  if (dropped) handleSelectUploadFile(dropped);
                }}
                onClick={() => uploadInputRef.current?.click()}
              >
                <input
                  ref={uploadInputRef}
                  type="file"
                  accept=".dat,.tar,application/octet-stream,text/plain"
                  onChange={(event) => {
                    const selected = event.target.files?.[0];
                    event.target.value = "";
                    if (selected) handleSelectUploadFile(selected);
                  }}
                />
                {pickedFile ? (
                  <>
                    <strong className="mono">{pickedFile.name}</strong>
                    <span>
                      {formatFileBytes(pickedFile.size)} · 点击或重新拖入可替换文件
                    </span>
                  </>
                ) : (
                  <>
                    <strong>将外部 .dat / .tar 文件拖到此处，或点击选择文件</strong>
                    <span>
                      支持报文对账（DRAFTLIST）、清算明细（CDCS_STL_DETAIL_DATA）、结清票据（SETTLE_CD_DATA）、提示付款拒付（DUE_PREST_UNPAID）
                    </span>
                  </>
                )}
              </div>

              <div className="recon-upload-fields">
                <div className="recon-modal-field">
                  <span className="recon-modal-field-label">
                    对账文件类型
                    {autoDetectedType && (
                      <em className="recon-detect-tag">已按文件名自动识别</em>
                    )}
                  </span>
                  <FilterCombobox
                    variant="dialog"
                    includeEmpty={false}
                    ariaLabel="对账文件类型"
                    value={uploadFileType}
                    disabled={fileOperationLoading}
                    options={EXPECTED_FILE_TYPES.map((type) => {
                      const meta = FILE_TYPE_META[type];
                      return {
                        value: type,
                        label: `${FILE_TYPE_LABELS[type] ?? type}${
                          meta?.reconSupported ? "" : "（暂不支持自动对账）"
                        }`,
                      };
                    })}
                    onChange={(nextType) => {
                      if (nextType) setUploadFileType(nextType);
                    }}
                  />
                </div>

                {pickedFile && (
                  <div className="recon-precheck-grid">
                    <div className="recon-precheck-item">
                      <span>识别渠道</span>
                      <strong className="mono">
                        {uploadDetectedChannel || "未包含 6 位渠道号"}
                      </strong>
                    </div>
                    <div className="recon-precheck-item">
                      <span>对账支持</span>
                      <strong className={uploadReconSupported ? "ok" : "warn"}>
                        {uploadReconSupported ? "支持自动对账" : "不支持对账"}
                      </strong>
                    </div>
                    <div className="recon-precheck-item">
                      <span>本地基准文件</span>
                      <strong className={uploadLocalMatch ? "ok" : "muted"}>
                        {uploadLocalMatch
                          ? `已就绪 #${uploadLocalMatch.id}（${
                              uploadLocalMatch.recordCount ?? 0
                            } 条）`
                          : "导入时自动生成快照"}
                      </strong>
                    </div>
                  </div>
                )}

                {!uploadReconSupported && (
                  <p className="form-error" role="alert">
                    当前后端仅支持「报文对账、清算结算明细、结清票据、提示付款拒付」四类文件对账，请切换正确类型或核对所选文件。
                  </p>
                )}
              </div>

              <div className="recon-modal-footer">
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() => setUploadModalOpen(false)}
                >
                  取消
                </button>
                <button
                  type="button"
                  disabled={
                    fileOperationLoading || !pickedFile || !uploadReconSupported
                  }
                  onClick={submitUpload}
                >
                  {fileOperationLoading ? "导入对账中…" : "导入并开始对账"}
                </button>
              </div>
            </div>
          </div>,
          document.body,
        )}

      {/* ==================== 弹层 2：手动生成单个文件（支持 force 强制重生成） ==================== */}
      {singleGenOpen &&
        createPortal(
          <div
            className="dialog-layer"
            role="dialog"
            aria-modal="true"
            aria-label="手动生成单个文件"
            onMouseDown={(event) => {
              if (event.target === event.currentTarget && !fileOperationLoading) {
                setSingleGenOpen(false);
              }
            }}
          >
            <div className="dialog-card recon-modal-card">
              <div className="recon-modal-head">
                <div>
                  <h3>手动生成单个日终文件</h3>
                  <p>
                    业务日期 <strong className="mono">{fileBusinessDate}</strong> · 单独补生成指定附录文件，可选强制忽略已有快照。
                  </p>
                </div>
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() => setSingleGenOpen(false)}
                >
                  关闭
                </button>
              </div>

              <div className="recon-upload-fields">
                <div className="recon-modal-field">
                  <span className="recon-modal-field-label">文件类型</span>
                  <FilterCombobox
                    variant="dialog"
                    includeEmpty={false}
                    ariaLabel="文件类型"
                    value={fileGenerate.fileType}
                    disabled={fileOperationLoading}
                    options={EXPECTED_FILE_TYPES.map((type) => ({
                      value: type,
                      label: `${FILE_TYPE_LABELS[type] ?? type}（${
                        FILE_TYPE_META[type]?.specRef ?? type
                      }）`,
                    }))}
                    onChange={(nextType) => {
                      if (!nextType) return;
                      setFileGenerate((current) => ({
                        ...current,
                        fileType: nextType,
                      }));
                    }}
                  />
                </div>

                <label className="recon-modal-field">
                  <span>生成原因 *</span>
                  <input
                    type="text"
                    value={fileGenerate.reason}
                    onChange={(event) =>
                      setFileGenerate((current) => ({
                        ...current,
                        reason: event.target.value,
                      }))
                    }
                    placeholder="如：联调单文件补生成"
                  />
                </label>

                <label className="file-check-toggle">
                  <input
                    type="checkbox"
                    checked={Boolean(fileGenerate.force)}
                    onChange={(event) =>
                      setFileGenerate((current) => ({
                        ...current,
                        force: event.target.checked,
                      }))
                    }
                  />
                  强制重生成（<code>force=true</code>，忽略当日已有快照并生成新序号）
                </label>
              </div>

              <div className="recon-modal-footer">
                <button
                  type="button"
                  className="ghost"
                  disabled={fileOperationLoading}
                  onClick={() => setSingleGenOpen(false)}
                >
                  取消
                </button>
                <button
                  type="button"
                  disabled={
                    fileOperationLoading ||
                    !fileDateReady ||
                    !String(fileGenerate.reason ?? "").trim()
                  }
                  onClick={async () => {
                    const created = await generateFile(fileGenerate);
                    if (created) setSingleGenOpen(false);
                  }}
                >
                  {fileOperationLoading ? "生成中…" : "确认生成"}
                </button>
              </div>
            </div>
          </div>,
          document.body,
        )}
    </section>
  );
}
