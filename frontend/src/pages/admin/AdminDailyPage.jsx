import { useEffect, useState } from "react";
import { Link, useSearchParams } from "react-router-dom";
import { CalendarCheck2, ClipboardCheck, RefreshCw, Settings2, Shuffle } from "lucide-react";
import { getTodayProblem } from "../../api/dailyProblem";
import { pendingProblemLists, regenerateDaily, redrawSlot } from "../../api/admin";
import ProblemCard from "../../components/ui/ProblemCard";
import { CardSkeleton } from "../../components/ui/Skeleton";
import PageHeading from "../../components/ui/PageHeading";
import ProblemListReview from "../../components/admin/ProblemListReview";
import ContestSyncPanel from "../../components/admin/ContestSyncPanel";

export default function AdminDailyPage() {
  const [params] = useSearchParams();
  const reviewing = params.get("tab") === "reviews";
  const [queue, setQueue] = useState(null);
  const [queueError, setQueueError] = useState("");
  const [revision, setRevision] = useState(0);

  function refresh() {
    setQueue(null);
    setQueueError("");
    setRevision(value => value + 1);
  }

  useEffect(() => {
    let active = true;
    pendingProblemLists().then(resp => {
      if (resp.code !== 200) throw new Error(resp.message || "读取审核列表失败");
      if (active) setQueue(resp.data);
    }).catch(error => { if (active) setQueueError(error.message || "读取审核列表失败"); });
    return () => { active = false; };
  }, [revision]);

  return (
    <div className="stack-y-5">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <PageHeading icon={Settings2} title="题目与题单管理" tone="violet" />
        <nav aria-label="管理项目" className="training-sections inline-flex max-w-full flex-wrap gap-1 rounded-2xl border border-border p-1.5">
          <Link to="/admin/daily" aria-current={!reviewing ? "page" : undefined}
            className="training-section-link inline-flex items-center justify-center gap-2 px-3 text-sm font-bold text-text-secondary">
            <CalendarCheck2 size={17} aria-hidden="true" />每日一题
          </Link>
          <Link to="?tab=reviews" aria-current={reviewing ? "page" : undefined}
            className="training-section-link inline-flex items-center justify-center gap-2 px-3 text-sm font-bold text-text-secondary">
            <ClipboardCheck size={17} aria-hidden="true" />题单审核
            {!!queue?.length && <span className="rounded-full bg-tone-blue px-2 py-0.5 text-xs text-ink-blue">{queue.length}</span>}
          </Link>
        </nav>
      </header>
      <ContestSyncPanel />
      {reviewing ? <ProblemListReview queue={queue} error={queueError} refresh={refresh} /> : <DailyPanel />}
    </div>
  );
}

function DailyPanel() {
  const [today, setToday] = useState(null);
  const [revision, setRevision] = useState(0);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    let active = true;
    setLoading(true);
    getTodayProblem().then(resp => {
      if (resp.code !== 200) throw new Error(resp.message || "获取今日题目失败");
      if (active) setToday(resp.data);
    }).catch(error => {
      if (active) { setToday(null); setMessage(error.message || "加载失败，请刷新"); }
    }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [revision]);

  async function redraw(problem) {
    const type = problem.type;
    if (!window.confirm(`确定重抽 ${type}「${problem.name}」？已完成的打卡记录将保留。`)) return;
    setBusy(type);
    setMessage("");
    try {
      const resp = type === "DAILY" ? await regenerateDaily() : await redrawSlot(today.today, type.toLowerCase(), true);
      if (resp.code !== 200) throw new Error(resp.message || "重抽失败");
      setMessage(`${type} 已更新为「${resp.data.name}」`);
      setRevision(value => value + 1);
    } catch (error) {
      setMessage(error.message || "重抽失败，请稍后再试");
    } finally {
      setBusy(null);
    }
  }

  return (
    <section className="rounded-2xl border border-border bg-bg-primary p-4 sm:p-6">
      <header className="mb-4 flex flex-wrap items-center justify-between gap-3">
        <div>
          <h2 className="m-0 text-lg font-bold">今日题目</h2>
          <p className="mt-1 text-sm text-text-secondary">{today?.today && today.today + " · "}各档独立重抽，保留已有打卡记录。</p>
        </div>
        <button type="button" className="button-ghost inline-flex items-center gap-2" disabled={loading || !!busy}
          onClick={() => { setMessage(""); setRevision(value => value + 1); }}>
          <RefreshCw size={16} aria-hidden="true" />刷新
        </button>
      </header>
      {message && <p role="status" className="mb-3 rounded-xl bg-bg-secondary p-3 text-sm">{message}</p>}
      {loading ? <CardSkeleton /> : !today?.problems?.length ? <p>今日题目尚未生成</p> :
        <div className="grid gap-4">
          {today.problems.map(problem => {
            const type = problem.type;
            return <ProblemCard key={problem.problemKey} problem={problem} actions={
              <button type="button" disabled={!!busy} onClick={() => redraw(problem)}
                className="inline-flex min-h-11 items-center gap-2 rounded-xl border border-border bg-bg-primary px-4 text-sm font-semibold hover:bg-bg-secondary disabled:opacity-50">
                <Shuffle size={16} aria-hidden="true" />
                {busy === type ? "重抽中…" : type === "DAILY" ? "重新生成" : `重抽 ${type}`}
              </button>
            } />;
          })}
        </div>}
    </section>
  );
}
