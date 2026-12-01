import { useEffect, useState } from "react";
import { ClipboardCheck } from "lucide-react";
import { getTeamTrainingAttendance } from "../../api/contests";
import Pagination from "../ui/Pagination";
import { SECONDARY, TIME } from "./teamTrainingLinks";

const PAGE_SIZE = 20;
const STATUS = {
  COMPLETED: ["已完成", "bg-tone-mint text-success"],
  NO_POINTS: ["已参赛 · 无得分", "bg-tone-amber text-warning"],
  UNOFFICIAL: ["非正式参赛 · 不计考勤", "bg-tone-blue text-ink-blue"],
  NO_RECORD: ["榜单无记录", "bg-tone-amber text-warning"],
  NOT_SYNCED: ["未同步成绩", "bg-bg-secondary text-text-secondary"],
  NOT_COVERED: ["需重新同步", "bg-tone-blue text-ink-blue"],
  NOT_BOUND: ["未绑定 CF", "bg-bg-secondary text-text-secondary"],
};

export default function TeamTrainingAttendance({ contestId, revision }) {
  const [snapshot, setSnapshot] = useState(null);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  const [filter, setFilter] = useState("");
  const [page, setPage] = useState(1);

  useEffect(() => {
    const controller = new AbortController();
    setSnapshot(null);
    setError("");
    getTeamTrainingAttendance(contestId, controller.signal).then(response => {
      if (controller.signal.aborted) return;
      if (response?.code === 200 && response.data) setSnapshot(response.data);
      else setError(response?.message || "无法加载现役考勤");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法加载现役考勤");
    });
    return () => controller.abort();
  }, [contestId, revision, retry]);

  const members = snapshot?.members ?? [];
  const completed = members.filter(member => member.status === "COMPLETED").length;
  const filtered = filter ? members.filter(member => member.status === filter) : members;
  const pages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const currentPage = Math.min(page, pages);
  return <section className="training-panel" aria-label="现役完成情况">
    <header className="training-panel-heading">
      <div>
        <h3><ClipboardCheck size={18} aria-hidden="true" />现役完成情况</h3>
        <p>按当前现役名单核对：正式参赛且至少一题得正分即完成。</p>
      </div>
      {snapshot?.syncedAtSeconds && <span className="rounded-ui border border-border bg-tone-mint px-3 py-2 text-sm font-semibold text-success">
        已完成 {completed} / {members.length} 人
      </span>}
    </header>
    {error ? <div className="flex flex-wrap items-center gap-2">
      <p role="alert" className="m-0 text-sm text-error">{error}</p>
      <button type="button" className={SECONDARY} onClick={() => setRetry(value => value + 1)}>重试</button>
    </div> : !snapshot ? <p role="status" className="m-0 text-sm text-text-secondary">正在加载现役考勤…</p> : <>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="m-0 text-sm text-text-secondary">
          {snapshot.syncedAtSeconds ? "榜单更新于 " + TIME.format(snapshot.syncedAtSeconds * 1000) : "尚未同步榜单"}
        </p>
        {members.length > 0 && <label className="flex items-center gap-2 text-sm">完成状态
          <select className="min-h-10 rounded-ui border border-border bg-bg-primary px-2 text-sm" value={filter}
            onChange={event => { setFilter(event.target.value); setPage(1); }}>
            <option value="">全部状态</option>
            {Object.entries(STATUS).map(([key, [label]]) => <option key={key} value={key}>{label}</option>)}
          </select>
        </label>}
      </div>
      {!filtered.length ? <p className="m-0 text-sm text-text-secondary">{members.length ? "没有符合筛选的队员" : "暂无现役队员"}</p> :
        <div tabIndex={0} role="region" aria-label="现役考勤表（可横向滚动）" className="overflow-x-auto rounded-ui border border-border">
          <table className="w-full border-collapse text-sm">
            <thead className="bg-bg-secondary">
              <tr>{["站内成员", "CF 账号", "完成状态", "原排名", "总分", "得分题"].map(label =>
                <th key={label} scope="col" className="whitespace-nowrap px-3 py-2 text-left">{label}</th>)}</tr>
            </thead>
            <tbody>
              {filtered.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE).map(member => {
                const [label, tone] = STATUS[member.status] ?? ["未知", "bg-bg-secondary text-text-secondary"];
                return <tr key={member.userId} className="border-t border-border">
                  <th scope="row" className="min-w-28 px-3 py-2 text-left font-semibold">
                    {member.name}
                    {member.realName && <span className="block font-normal text-text-secondary">{member.realName}</span>}
                  </th>
                  <td className="px-3 py-2">{member.handle || "—"}</td>
                  <td className="px-3 py-2"><span className={"inline-block whitespace-nowrap rounded-full px-2 py-1 " + tone}>{label}</span></td>
                  <td className="px-3 py-2 tabular-nums">{member.rank ?? "—"}</td>
                  <td className="px-3 py-2 tabular-nums">{member.points ?? "—"}</td>
                  <td className="px-3 py-2 tabular-nums">{member.scoringProblems ?? "—"}</td>
                </tr>;
              })}
            </tbody>
          </table>
        </div>}
      <Pagination page={currentPage} totalPages={pages} onPageChange={setPage} />
    </>}
  </section>;
}
