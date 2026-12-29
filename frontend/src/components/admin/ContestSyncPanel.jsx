import { useEffect, useState } from "react";
import { CalendarClock, RefreshCw } from "lucide-react";
import { contestSyncStatus, syncContests } from "../../api/admin";

const platforms = { CODEFORCES: "Codeforces", ATCODER: "AtCoder", NOWCODER: "牛客", LUOGU: "洛谷" };

function describe(status) {
  if (!status) return "正在读取同步状态…";
  switch (status.phase) {
    case "AUTO": return "正在自动归档近期比赛，完成后可手动同步。";
    case "SCHEDULES": return "正在刷新四个平台的赛程，可离开此页。";
    case "DETAILS": return `正在同步题目和榜单 · ${status.processed} / ${status.total} 场，可离开此页。`;
    case "FAILED": return "同步中断，请稍后重试。未更新的比赛保留原有数据。";
    case "DONE": {
      const missing = status.failedPlatforms.map(key => platforms[key] || key);
      return [
        `上次手动同步：已处理 ${status.processed} 场`,
        status.incomplete > 0 && `${status.incomplete} 场数据不全`,
        missing.length > 0 && `${missing.join("、")}赛程未更新`,
      ].filter(Boolean).join(" · ");
    }
    default: return "刷新四站赛程，更新近 14 天的比赛题目和本站榜单。";
  }
}

export default function ContestSyncPanel() {
  const [status, setStatus] = useState(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const running = ["AUTO", "SCHEDULES", "DETAILS"].includes(status?.phase);

  useEffect(() => {
    if (submitting || error) return;
    const controller = new AbortController();
    let timer;
    async function read() {
      if (document.hidden) return;
      document.removeEventListener("visibilitychange", resume);
      try {
        const resp = await contestSyncStatus(controller.signal);
        if (resp.code !== 200) throw new Error(resp.message);
        if (!controller.signal.aborted) setStatus(resp.data);
      } catch {
        if (!controller.signal.aborted) setError("暂时无法读取同步状态。");
      }
    }
    function resume() {
      if (!document.hidden) {
        clearTimeout(timer);
        read();
      }
    }
    if (!status || running) timer = setTimeout(read, running ? 2500 : 0);
    document.addEventListener("visibilitychange", resume);
    return () => {
      clearTimeout(timer);
      controller.abort();
      document.removeEventListener("visibilitychange", resume);
    };
  }, [status, running, submitting, error]);

  async function start() {
    if (error) {
      setStatus(null);
      setError("");
      return;
    }
    setSubmitting(true);
    try {
      const resp = await syncContests();
      if (resp.code !== 200) throw new Error(resp.message);
      setStatus(resp.data);
    } catch (e) {
      setError(e.message || "未能确认同步状态。");
    } finally {
      setSubmitting(false);
    }
  }

  const busy = !error && (submitting || running);
  const warning = status?.phase === "FAILED" || status?.incomplete > 0 || status?.failedPlatforms?.length > 0;
  return <section className="flex flex-wrap items-center justify-between gap-3 rounded-2xl border border-border bg-bg-primary p-4 sm:px-6">
    <div className="min-w-0">
      <h2 className="m-0 flex items-center gap-2 text-base font-bold">
        <CalendarClock size={18} aria-hidden="true" className="text-ink-blue" />近期比赛
      </h2>
      <p role="status" className={`mb-0 mt-1 text-sm ${error ? "text-error" : warning ? "text-warning" : "text-text-secondary"}`}>
        {error || describe(status)}
      </p>
    </div>
    <button className="button-ghost inline-flex min-h-11 items-center gap-2 disabled:opacity-60" type="button"
      disabled={!error && (!status || busy)} onClick={start}>
      <RefreshCw size={16} aria-hidden="true" className={busy ? "animate-spin" : ""} />
      {error ? "刷新状态" : busy ? "同步中…" : "手动同步比赛"}
    </button>
  </section>;
}
