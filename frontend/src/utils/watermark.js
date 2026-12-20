/**
 * 零数据库负载的业务域水位线变更探测工具。
 *
 * <p>配合后端 {@code GET /api/system/watermarks?domains=...}，当目标业务域内存版本号未变化时
 * 返回 {@code false}，让高频 2~5 秒轮询在空闲期彻底跳过重列表查询（DB QPS = 0）。
 */
export async function probeDomainChanged(domain, lastVersionRef, signal) {
  if (!domain) return true;
  try {
    const response = await fetch(
      `/api/system/watermarks?domains=${encodeURIComponent(domain)}`,
      { signal },
    );
    if (!response.ok) {
      return true;
    }
    const body = await response.json();
    const raw = body?.versions?.[domain];
    const nextVersion = Number(raw);
    if (!Number.isFinite(nextVersion)) {
      return true;
    }
    if (
      lastVersionRef.current !== null &&
      lastVersionRef.current === nextVersion
    ) {
      return false;
    }
    lastVersionRef.current = nextVersion;
    return true;
  } catch (err) {
    if (err?.name === "AbortError") {
      return false;
    }
    return true;
  }
}
