import { useCallback, useEffect, useRef, useState } from "react";
import { EMPTY_FILE_FILTERS, EMPTY_RECON_FILTERS } from "../constants/filters";
import { unlockAchievement } from "../utils/achievements";
import { startGuardedPoll } from "../utils/polling";
import { probeDomainChanged } from "../utils/watermark";
import { loadFailure, useLoadFeedback } from "./useLoadFeedback";

/**
 * 日终文件与对账差异管理领域 Hook。
 */
export function useReconciliationDomain({
  activePage,
  autoRefresh,
  linkedFileRun,
  linkedFileDate,
  askForm,
  showNotice,
  clearNotice,
  reportLoadError,
  clearLoadError,
}) {
  const [fileJobs, setFileJobs] = useState([]);
  const [fileTotal, setFileTotal] = useState(0);
  const [filePage, setFilePage] = useState(0);
  const [filePageSize, setFilePageSize] = useState(100);
  const [fileFilters, setFileFilters] = useState(EMPTY_FILE_FILTERS);
  const [fileBusinessDate, setFileBusinessDate] = useState("");
  const [fileDayIndex, setFileDayIndex] = useState([]);
  const [fileGenerate, setFileGenerate] = useState({
    businessDate: "",
    fileType: "MESSAGE_RECONCILIATION",
    reason: "联调手工生成日终文件",
  });
  const [fileDetail, setFileDetail] = useState(null);
  const [fileOperationLoading, setFileOperationLoading] = useState(false);

  const [reconciliationRuns, setReconciliationRuns] = useState([]);
  const [reconciliationTotal, setReconciliationTotal] = useState(0);
  const [reconciliationPage, setReconciliationPage] = useState(0);
  const [reconciliationPageSize, setReconciliationPageSize] = useState(20);
  const [reconciliationFilters, setReconciliationFilters] =
    useState(EMPTY_RECON_FILTERS);
  const [reconciliationDetail, setReconciliationDetail] = useState(null);

  const fileListRequestId = useRef(0);
  const fileDayIndexRequestId = useRef(0);
  const fileDetailRequestId = useRef(0);
  const reconListRequestId = useRef(0);
  const reconDetailRequestId = useRef(0);

  const selectFileBusinessDate = useCallback((date) => {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date ?? "")) return;
    setFileBusinessDate((current) => {
      if (current && current !== date) {
        fileDetailRequestId.current += 1;
        reconDetailRequestId.current += 1;
        setFileDetail(null);
        setReconciliationDetail(null);
      }
      return date;
    });
  }, []);

  useEffect(() => {
    if (!fileBusinessDate) return;
    setFileFilters((current) =>
      current.businessDate === fileBusinessDate
        ? current
        : { ...current, businessDate: fileBusinessDate },
    );
    setReconciliationFilters((current) =>
      current.businessDate === fileBusinessDate
        ? current
        : { ...current, businessDate: fileBusinessDate },
    );
    setFileGenerate((current) =>
      current.businessDate === fileBusinessDate
        ? current
        : { ...current, businessDate: fileBusinessDate },
    );
  }, [fileBusinessDate]);

  useEffect(() => {
    if (!linkedFileDate) return;
    selectFileBusinessDate(linkedFileDate);
    setFilePage(0);
    setReconciliationPage(0);
  }, [linkedFileDate, selectFileBusinessDate]);

  useEffect(() => {
    if (linkedFileRun) setFileDetail(null);
  }, [linkedFileRun]);

  useEffect(() => {
    if (activePage !== "reconciliation" || linkedFileRun) return undefined;
    setFilePage(0);
    setFilePageSize(100);
    return undefined;
  }, [activePage, linkedFileRun]);

  const loadFilesRaw = useCallback(
    async (signal) => {
      const requestId = ++fileListRequestId.current;
      const params = new URLSearchParams({
        page: String(filePage),
        size: String(filePageSize),
      });
      for (const [name, value] of Object.entries(fileFilters)) {
        const normalized = String(value ?? "").trim();
        if (normalized) params.set(name, normalized);
      }
      const response = await fetch(`/api/files/page?${params.toString()}`, {
        signal,
      });
      if (requestId !== fileListRequestId.current) return;
      if (!response.ok) throw loadFailure("/api/files/page", response.status);
      const page = await response.json();
      if (requestId !== fileListRequestId.current) return;
      const total = Number(page.total) || 0;
      setFileJobs(Array.isArray(page.items) ? page.items : []);
      setFileTotal(total);
      const lastPage = Math.max(0, Math.ceil(total / filePageSize) - 1);
      if (filePage > lastPage) setFilePage(lastPage);
    },
    [fileFilters, filePage, filePageSize],
  );

  const loadFiles = useLoadFeedback(
    loadFilesRaw,
    "/api/files/page",
    reportLoadError,
    clearLoadError,
    "reconciliation",
  );

  const loadFileDayIndexRaw = useCallback(async (signal) => {
    const requestId = ++fileDayIndexRequestId.current;
    const response = await fetch("/api/files/page?page=0&size=100", { signal });
    if (!response.ok) throw loadFailure("/api/files/page", response.status);
    const page = await response.json();
    if (requestId !== fileDayIndexRequestId.current) return [];
    const items = Array.isArray(page.items) ? page.items : [];
    const byDate = new Map();
    for (const job of items) {
      const date = job.businessDate;
      if (!date) continue;
      const entry = byDate.get(date) ?? {
        businessDate: date,
        fileCount: 0,
        failedCount: 0,
        downloadableCount: 0,
        latestGeneratedAt: null,
        hasCompletionMarker: false,
      };
      entry.fileCount += 1;
      if (job.jobStatus === "FAILED") entry.failedCount += 1;
      if (job.artifactId) entry.downloadableCount += 1;
      if (
        job.generatedAt &&
        (!entry.latestGeneratedAt || job.generatedAt > entry.latestGeneratedAt)
      ) {
        entry.latestGeneratedAt = job.generatedAt;
      }
      if (job.fileType === "COMPLETION_MARKER") entry.hasCompletionMarker = true;
      byDate.set(date, entry);
    }
    const days = Array.from(byDate.values()).sort((left, right) =>
      right.businessDate.localeCompare(left.businessDate),
    );
    setFileDayIndex(days);
    return days;
  }, []);

  const loadFileDayIndex = useLoadFeedback(
    loadFileDayIndexRaw,
    "/api/files/page",
    reportLoadError,
    clearLoadError,
    "reconciliation",
  );

  const loadFileDetail = useCallback(
    async (jobId) => {
      const requestId = ++fileDetailRequestId.current;
      try {
        const response = await fetch(`/api/files/${jobId}`);
        if (requestId !== fileDetailRequestId.current) return;
        if (!response.ok) {
          showNotice("文件详情加载失败");
          return;
        }
        const body = await response.json();
        if (requestId !== fileDetailRequestId.current) return;
        setFileDetail(body);
        setReconciliationDetail(null);
      } catch {
        if (requestId === fileDetailRequestId.current) {
          showNotice("文件详情加载失败，请检查网络连接");
        }
      }
    },
    [showNotice],
  );

  const loadReconciliationsRaw = useCallback(
    async (signal) => {
      const requestId = ++reconListRequestId.current;
      const params = new URLSearchParams({
        page: String(reconciliationPage),
        size: String(reconciliationPageSize),
      });
      for (const [name, value] of Object.entries(reconciliationFilters)) {
        const normalized = String(value ?? "").trim();
        if (normalized) params.set(name, normalized);
      }
      const response = await fetch(
        `/api/reconciliations/page?${params.toString()}`,
        { signal },
      );
      if (requestId !== reconListRequestId.current) return;
      if (!response.ok) {
        throw loadFailure("/api/reconciliations/page", response.status);
      }
      const page = await response.json();
      if (requestId !== reconListRequestId.current) return;
      const total = Number(page.total) || 0;
      setReconciliationRuns(Array.isArray(page.items) ? page.items : []);
      setReconciliationTotal(total);
      const lastPage = Math.max(
        0,
        Math.ceil(total / reconciliationPageSize) - 1,
      );
      if (reconciliationPage > lastPage) setReconciliationPage(lastPage);
    },
    [reconciliationFilters, reconciliationPage, reconciliationPageSize],
  );

  const loadReconciliations = useLoadFeedback(
    loadReconciliationsRaw,
    "/api/reconciliations/page",
    reportLoadError,
    clearLoadError,
    "reconciliation",
  );

  const loadReconciliationDetail = useCallback(
    async (runId) => {
      const requestId = ++reconDetailRequestId.current;
      try {
        const response = await fetch(`/api/reconciliations/${runId}`);
        if (requestId !== reconDetailRequestId.current) return;
        if (!response.ok) {
          showNotice("对账详情加载失败");
          return;
        }
        const body = await response.json();
        if (requestId !== reconDetailRequestId.current) return;
        setReconciliationDetail(body);
        setFileDetail(null);
      } catch {
        if (requestId === reconDetailRequestId.current) {
          showNotice("对账详情加载失败，请检查网络连接");
        }
      }
    },
    [showNotice],
  );

  const generateFile = useCallback(
    async (overridePayload = null) => {
      const payload = overridePayload
        ? { ...fileGenerate, ...overridePayload }
        : fileGenerate;
      if (!payload.businessDate || !String(payload.reason ?? "").trim()) {
        showNotice("业务日期和生成原因不能为空");
        return null;
      }
      setFileOperationLoading(true);
      clearNotice();
      try {
        const response = await fetch("/api/files", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            businessDate: payload.businessDate,
            fileType: payload.fileType,
            reason: String(payload.reason).trim(),
            force: Boolean(payload.force),
          }),
        });
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "文件生成失败");
        showNotice(`文件 ${body.fileName ?? body.id} 已生成并可下载`);
        await Promise.all([loadFiles(), loadFileDetail(body.id), loadFileDayIndex()]);
        return body;
      } catch (error) {
        showNotice(error.message);
        return null;
      } finally {
        setFileOperationLoading(false);
      }
    },
    [clearNotice, fileGenerate, loadFileDayIndex, loadFileDetail, loadFiles, showNotice],
  );

  const generateDailyFileSet = useCallback(async () => {
    if (!fileGenerate.businessDate || !fileGenerate.reason.trim()) {
      showNotice("业务日期和生成原因不能为空");
      return;
    }
    setFileOperationLoading(true);
    clearNotice();
    try {
      const response = await fetch("/api/files/daily-set", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          businessDate: fileGenerate.businessDate,
          reason: fileGenerate.reason,
        }),
      });
      const body = await response.json();
      if (!response.ok) throw new Error(body.message ?? "日终文件集生成失败");
      showNotice(
        body.errors?.length > 0
          ? `日终文件生成完成，${body.errors.length} 类失败，其余成功`
          : `日终文件生成完成，完成标记${body.completionMarker ? "已生成" : "未生成"}`,
      );
      await Promise.all([loadFiles(), loadFileDayIndex()]);
      if (body.files?.[0]?.id) await loadFileDetail(body.files[0].id);
    } catch (error) {
      showNotice(error.message);
    } finally {
      setFileOperationLoading(false);
    }
  }, [clearNotice, fileGenerate, loadFileDayIndex, loadFileDetail, loadFiles, showNotice]);

  const retryFile = useCallback(
    async (job) => {
      const values = await askForm({
        title: "重新生成文件",
        message: `文件任务 #${job.id} 将生成新的文件产物和文件序号，原文件与传输历史保留。`,
        fields: [
          { name: "reason", label: "重生成原因", defaultValue: "重试生成文件" },
        ],
        confirmLabel: "确认重新生成",
      });
      if (!values) return;
      const reason = values.reason.trim();
      if (!reason) return;
      setFileOperationLoading(true);
      clearNotice();
      try {
        const params = new URLSearchParams({ reason });
        const response = await fetch(
          `/api/files/${job.id}/retry?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "文件重生成失败");
        showNotice(`已生成新文件任务 #${body.id}`);
        await Promise.all([loadFiles(), loadFileDetail(body.id), loadFileDayIndex()]);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setFileOperationLoading(false);
      }
    },
    [askForm, clearNotice, loadFileDayIndex, loadFileDetail, loadFiles, showNotice],
  );

  const transferFile = useCallback(
    async (job, transferType, directOptions = null) => {
      const actionLabel = transferType === "PUSH" ? "推送" : "重传";
      const fileNameChannel = String(job.fileName ?? "").match(
        /(?:^|[-_])(\d{6})(?:[-_.]|$)/,
      )?.[1];
      let targetParticipant = "";
      let reason = "";
      let simulateFailure = false;
      if (directOptions) {
        targetParticipant = String(
          directOptions.targetParticipant ?? fileNameChannel ?? "EXTERNAL",
        ).trim();
        reason = String(
          directOptions.reason ??
            (transferType === "PUSH" ? "联调文件推送" : "前次传输失败后重传"),
        ).trim();
        simulateFailure = Boolean(directOptions.simulateFailure);
        if (!targetParticipant || !reason) {
          showNotice("接收机构和操作原因不能为空");
          return null;
        }
      } else {
        const values = await askForm({
          title: `${actionLabel}文件`,
          message: `文件 #${job.id} 将${actionLabel}给指定接收机构，并记录传输审计。`,
          fields: [
            {
              name: "targetParticipant",
              label: "接收机构",
              defaultValue: fileNameChannel || "EXTERNAL",
            },
            {
              name: "reason",
              label: `${actionLabel}原因`,
              defaultValue:
                transferType === "PUSH"
                  ? "联调文件推送"
                  : "前次传输失败后重传",
            },
            {
              name: "simulateFailure",
              label: "模拟结果",
              defaultValue: "false",
              options: [
                { value: "false", label: "正常传输" },
                { value: "true", label: "模拟传输失败（用于验证重传）" },
              ],
            },
          ],
          confirmLabel: `确认${actionLabel}`,
        });
        if (!values) return null;
        targetParticipant = values.targetParticipant.trim();
        reason = values.reason.trim();
        simulateFailure = values.simulateFailure === "true";
        if (!targetParticipant || !reason) return null;
      }
      setFileOperationLoading(true);
      clearNotice();
      try {
        const params = new URLSearchParams({
          targetParticipant,
          reason,
          simulateFailure: String(simulateFailure),
        });
        const endpoint = transferType === "PUSH" ? "push" : "retransmit";
        const response = await fetch(
          `/api/files/${job.id}/${endpoint}?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? `文件${actionLabel}失败`);
        showNotice(
          body.transferStatus === "SUCCEEDED"
            ? `文件 #${job.id} 已${actionLabel}至 ${body.targetParticipant}`
            : `文件 #${job.id} ${actionLabel}结果：${body.transferStatus}`,
        );
        await Promise.all([loadFiles(), loadFileDetail(job.id), loadFileDayIndex()]);
        return body;
      } catch (error) {
        showNotice(error.message);
        return null;
      } finally {
        setFileOperationLoading(false);
      }
    },
    [askForm, clearNotice, loadFileDayIndex, loadFileDetail, loadFiles, showNotice],
  );

  const importReconciliationFile = useCallback(
    async (inputOrFile, explicitFileType = null) => {
      let file = null;
      if (inputOrFile && typeof inputOrFile === "object" && "target" in inputOrFile) {
        file = inputOrFile.target.files?.[0] ?? null;
        inputOrFile.target.value = "";
      } else {
        file = inputOrFile ?? null;
      }
      if (!file) return null;
      if (!fileGenerate.businessDate) {
        showNotice("票交所业务日期尚未加载，请稍后重试");
        return null;
      }
      const targetFileType = explicitFileType || fileGenerate.fileType;
      setFileOperationLoading(true);
      clearNotice();
      try {
        const form = new FormData();
        form.append("businessDate", fileGenerate.businessDate);
        form.append("fileType", targetFileType);
        form.append("file", file);
        const response = await fetch("/api/files/import", {
          method: "POST",
          body: form,
        });
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "外部文件导入失败");
        if (body.reconStatus === "BALANCED") {
          unlockAchievement("recon-master");
        }
        showNotice(
          body.reconStatus === "BALANCED"
            ? "外部文件导入完成，对账已平账"
            : body.reconStatus === "FAILED"
              ? `外部文件导入完成，对账失败：${body.errorMessage ?? "请查看详情"}`
              : `外部文件导入完成，发现 ${body.differenceCount ?? 0} 条差异`,
        );
        await Promise.all([loadFiles(), loadReconciliations(), loadFileDayIndex()]);
        await loadReconciliationDetail(body.id);
        return body;
      } catch (error) {
        showNotice(error.message);
        return null;
      } finally {
        setFileOperationLoading(false);
      }
    },
    [
      clearNotice,
      fileGenerate,
      loadFileDayIndex,
      loadFiles,
      loadReconciliationDetail,
      loadReconciliations,
      showNotice,
    ],
  );

  const rerunReconciliation = useCallback(
    async (run) => {
      setFileOperationLoading(true);
      clearNotice();
      try {
        const response = await fetch(`/api/reconciliations/${run.id}/rerun`, {
          method: "POST",
        });
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "重新对账失败");
        if (body.reconStatus === "BALANCED") unlockAchievement("recon-master");
        showNotice(`已创建对账运行 #${body.id}`);
        await Promise.all([
          loadReconciliations(),
          loadReconciliationDetail(body.id),
        ]);
      } catch (error) {
        showNotice(error.message);
      } finally {
        setFileOperationLoading(false);
      }
    },
    [clearNotice, loadReconciliationDetail, loadReconciliations, showNotice],
  );

  const handleReconciliationDifference = useCallback(
    async (difference, status) => {
      const actionMeta =
        status === "IGNORED"
          ? { title: "忽略对账差异", label: "已忽略", defaultReason: "测试环境确认可忽略" }
          : status === "CORRECTED"
            ? { title: "标记差异已修正", label: "已修正", defaultReason: "已核对并修正对应业务记录" }
            : { title: "确认对账差异", label: "已确认", defaultReason: "已人工核对" };
      const values = await askForm({
        title: actionMeta.title,
        message: `差异 #${difference.id}（业务键 ${
          difference.businessKey ?? "-"
        }）将标记为${actionMeta.label}，处理原因会写入差异记录。`,
        fields: [
          { name: "reason", label: "处理原因", defaultValue: actionMeta.defaultReason },
        ],
        confirmLabel: "提交处理",
      });
      if (!values) return false;
      const reason = values.reason.trim();
      if (!reason) return false;
      setFileOperationLoading(true);
      clearNotice();
      try {
        const params = new URLSearchParams({ status, reason });
        const response = await fetch(
          `/api/reconciliations/differences/${difference.id}/handle?${params.toString()}`,
          { method: "POST" },
        );
        const body = await response.json();
        if (!response.ok) throw new Error(body.message ?? "差异处理失败");
        showNotice(`差异 #${difference.id} 已更新为${actionMeta.label}`);
        await Promise.all([
          loadReconciliations(),
          loadReconciliationDetail(reconciliationDetail.run.id),
        ]);
        return true;
      } catch (error) {
        showNotice(error.message);
        return false;
      } finally {
        setFileOperationLoading(false);
      }
    },
    [
      askForm,
      clearNotice,
      loadReconciliationDetail,
      loadReconciliations,
      reconciliationDetail?.run?.id,
      showNotice,
    ],
  );

  const batchHandleReconciliationDifferences = useCallback(
    async (differences, status) => {
      const pending = (differences ?? []).filter(
        (item) => item.handleStatus === "OPEN",
      );
      if (pending.length === 0) return false;
      const actionMeta =
        status === "IGNORED"
          ? { title: "批量忽略对账差异", label: "已忽略", defaultReason: "测试环境批量确认可忽略" }
          : status === "CORRECTED"
            ? { title: "批量标记已修正", label: "已修正", defaultReason: "已核对并批量标记修正" }
            : { title: "批量确认对账差异", label: "已确认", defaultReason: "已人工批量核对确认" };
      const values = await askForm({
        title: actionMeta.title,
        message: `已选中的 ${pending.length} 条待处理差异将统一标记为${actionMeta.label}。`,
        fields: [
          {
            name: "reason",
            label: "统一处理原因",
            defaultValue: actionMeta.defaultReason,
          },
        ],
        confirmLabel: `提交处理（${pending.length} 条）`,
      });
      if (!values) return false;
      const reason = values.reason.trim();
      if (!reason) return false;
      setFileOperationLoading(true);
      clearNotice();
      try {
        const runId = reconciliationDetail?.run?.id;
        let succeeded = 0;
        let failed = 0;
        if (runId) {
          const response = await fetch(
            `/api/reconciliations/${runId}/differences/handle-batch`,
            {
              method: "POST",
              headers: { "Content-Type": "application/json" },
              body: JSON.stringify({
                ids: pending.map((item) => item.id),
                status,
                reason,
              }),
            },
          );
          const body = await response.json();
          if (!response.ok) throw new Error(body.message ?? "批量差异处理失败");
          succeeded = Number(body.updatedCount) || 0;
          failed = Math.max(0, pending.length - succeeded);
        } else {
          for (const difference of pending) {
            try {
              const params = new URLSearchParams({ status, reason });
              const response = await fetch(
                `/api/reconciliations/differences/${difference.id}/handle?${params.toString()}`,
                { method: "POST" },
              );
              if (response.ok) succeeded += 1;
              else failed += 1;
            } catch {
              failed += 1;
            }
          }
        }
        showNotice(
          failed > 0
            ? `批量处理完成：${succeeded} 条成功，${failed} 条跳过/失败`
            : `已将 ${succeeded} 条差异统一标记为${actionMeta.label}`,
        );
        if (runId) {
          await Promise.all([
            loadReconciliations(),
            loadReconciliationDetail(runId),
          ]);
        }
        return succeeded > 0;
      } catch (error) {
        showNotice(error.message);
        return false;
      } finally {
        setFileOperationLoading(false);
      }
    },
    [
      askForm,
      clearNotice,
      loadReconciliationDetail,
      loadReconciliations,
      reconciliationDetail?.run?.id,
      showNotice,
    ],
  );

  useEffect(() => {
    if (activePage !== "reconciliation" || linkedFileRun) return undefined;
    loadFileDayIndex();
    if (!autoRefresh) return undefined;
    return startGuardedPoll((signal) => loadFileDayIndex(signal), 60000);
  }, [activePage, autoRefresh, linkedFileRun, loadFileDayIndex]);

  const reconWatermarkRef = useRef(null);

  useEffect(() => {
    if (activePage !== "reconciliation" || linkedFileRun) return undefined;
    reconWatermarkRef.current = null;
    loadFiles();
    loadReconciliations();
    if (!autoRefresh) return undefined;
    return startGuardedPoll(async (signal) => {
      const changed = await probeDomainChanged(
        "reconciliation",
        reconWatermarkRef,
        signal,
      );
      if (!changed) return;
      await Promise.all([loadFiles(signal), loadReconciliations(signal)]);
    }, 3000);
  }, [
    activePage,
    autoRefresh,
    linkedFileRun,
    loadFiles,
    loadReconciliations,
  ]);

  const resetDetailsOnBusinessDateChange = useCallback(
    (previous, nextBusinessDate) => {
      setFileBusinessDate((current) => {
        if (current === previous) {
          fileDetailRequestId.current += 1;
          reconDetailRequestId.current += 1;
          setFileDetail(null);
          setReconciliationDetail(null);
          return nextBusinessDate;
        }
        return current;
      });
    },
    [],
  );

  return {
    fileJobs,
    fileTotal,
    filePage,
    filePageSize,
    setFilePage,
    setFilePageSize,
    fileFilters,
    setFileFilters,
    fileBusinessDate,
    setFileBusinessDate,
    fileDayIndex,
    selectFileBusinessDate,
    fileGenerate,
    setFileGenerate,
    fileDetail,
    setFileDetail,
    fileOperationLoading,
    loadFiles,
    loadFileDayIndex,
    loadFileDetail,
    generateFile,
    generateDailyFileSet,
    retryFile,
    transferFile,
    importReconciliationFile,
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
    loadReconciliations,
    loadReconciliationDetail,
    rerunReconciliation,
    handleReconciliationDifference,
    batchHandleReconciliationDifferences,
    resetDetailsOnBusinessDateChange,
  };
}
