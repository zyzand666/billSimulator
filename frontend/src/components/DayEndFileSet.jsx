import { useEffect, useState } from "react";
import { FILE_STATUS_LABELS, FILE_TYPE_LABELS } from "../constants/labels";
import "../styles/reconciliation.css";
import { StatusPill } from "./StatusPill";

export function DayEndFileSet({ runId, runStatus, onOpenFile }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setError("");
    fetch(`/api/files/day-end-runs/${runId}`, { signal: controller.signal })
      .then((response) => {
        if (response.status === 404) throw new Error("未找到该日终文件运行");
        if (!response.ok) throw new Error(`文件清单加载失败（HTTP ${response.status}）`);
        return response.json();
      })
      .then((result) => {
        if (!controller.signal.aborted) setData(result);
      })
      .catch((exception) => {
        if (!controller.signal.aborted) setError(exception.message);
      });
    return () => controller.abort();
  }, [runId, runStatus, refresh]);

  const pending = ["CREATED", "RUNNING"].includes(data?.runStatus);
  const jobsByType = new Map();
  for (const job of data?.jobs ?? []) {
    if (!jobsByType.has(job.fileType)) jobsByType.set(job.fileType, []);
    jobsByType.get(job.fileType).push(job);
  }
  const readyTypes = new Set(
    [...jobsByType.entries()]
      .filter(([, list]) => list.some((job) => job.artifactStatus === "AVAILABLE"))
      .map(([fileType]) => fileType),
  );
  const totalFiles = data?.jobs?.length ?? 0;

  return (
    <section className="day-end-file-set">
      <div className="panel-title">
        <div>
          <h3>日终文件清单</h3>
          {data && <p>{data.businessDate} · 运行 #{runId} · {readyTypes.size}/{data.definitions.length} 项可下载 · 共 {totalFiles} 个文件</p>}
        </div>
        <div className={onOpenFile ? "toolbar" : "toolbar day-end-detail-actions"}>
          {onOpenFile ? (
            <>
              <a className="ghost button-link" href={`#day-end?runId=${runId}`}>返回日终运行</a>
              {data && (
                <a className="ghost button-link" href={`#reconciliation?businessDate=${data.businessDate}`}>
                  查看该日全部文件
                </a>
              )}
            </>
          ) : (
            <a className="ghost button-link" href={`#reconciliation?dayEndRunId=${runId}`}>
              在对账与文件中打开
            </a>
          )}
          <button type="button" className="ghost" onClick={() => setRefresh((count) => count + 1)}>
            刷新清单
          </button>
        </div>
      </div>
      {error && <p className="form-error" role="alert">{error}</p>}
      {!data && !error && <p className="muted" role="status">正在加载文件清单…</p>}
      {data && (
        <div className="table-wrap">
          <table>
            <thead>
              <tr><th>文件类型</th><th>任务 / 文件</th><th>生成状态</th>{onOpenFile && <th>操作</th>}</tr>
            </thead>
            <tbody>
              {data.definitions.map((definition) => {
                const { fileType } = definition;
                const typeJobs = jobsByType.get(fileType) ?? [];
                const isMarker = fileType === "COMPLETION_MARKER";
                if (typeJobs.length === 0) {
                  return (
                    <tr key={fileType}>
                      <td>{FILE_TYPE_LABELS[fileType] ?? fileType}</td>
                      <td>—</td>
                      <td>
                        <span className="muted">
                          {pending ? "等待处理" : isMarker && data.runStatus !== "SUCCEEDED"
                            ? "未生成完成标记" : "无可确认记录"}
                        </span>
                      </td>
                      {onOpenFile && <td>—</td>}
                    </tr>
                  );
                }
                return typeJobs.map((job, index) => (
                  <tr key={`${fileType}:${job.id}`}>
                    <td>
                      {index === 0
                        ? (FILE_TYPE_LABELS[fileType] ?? fileType)
                        : <span className="muted">↳ 同类型渠道文件</span>}
                    </td>
                    <td>
                      <strong>#{job.id}</strong>
                      {job.fileName && <small className="mono">{job.fileName}</small>}
                    </td>
                    <td>
                      <StatusPill value={job.jobStatus} labels={FILE_STATUS_LABELS} />
                      {job.errorMessage && <small>{job.errorMessage}</small>}
                    </td>
                    {onOpenFile && (
                      <td>
                        <div className="operation-group compact-actions">
                          <button type="button" className="ghost" onClick={() => onOpenFile(job.id)}>详情</button>
                          {job.artifactStatus === "AVAILABLE" && (
                            <a className="ghost button-link" href={`/api/files/${job.id}/download`}>下载</a>
                          )}
                        </div>
                      </td>
                    )}
                  </tr>
                ));
              })}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
