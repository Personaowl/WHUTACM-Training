import { useEffect, useState } from "react";
import { BookOpen, Download } from "lucide-react";
import { downloadTeamTrainingEditorial, getTeamTrainingResources } from "../../api/contests";
import Pagination from "../ui/Pagination";
import { SECONDARY as BUTTON, TIME } from "./teamTrainingLinks";

const PAGE_SIZE = 20;

function StandingsTable({ standings, memberNames }) {
  const [page, setPage] = useState(1);
  const pages = Math.max(1, Math.ceil(standings.rows.length / PAGE_SIZE));
  const currentPage = Math.min(page, pages);
  const rows = standings.rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  return (
    <>
      <p className="m-0 text-sm text-text-secondary">更新于 {TIME.format(standings.syncedAtSeconds * 1000)} · 仅显示匹配到本站账号的正式参赛记录，保留原榜单名次。</p>
      {!rows.length ? <p className="m-0 text-sm">榜单已读取，未匹配到本站队员。</p> : (
        <div tabIndex={0} role="region" aria-label="训练赛榜单（可横向滚动）" className="max-w-full overflow-x-auto rounded-ui border border-border bg-bg-primary">
          <table className="w-full border-collapse text-sm">
            <thead className="bg-bg-secondary">
              <tr>
                {["原排名", "本站成员 / CF 账号", "总分"].map(title => <th key={title} scope="col" className="whitespace-nowrap px-3 py-2 text-left">{title}</th>)}
                {standings.problems.map((problem, i) => <th key={i} scope="col" title={problem.name} className="whitespace-nowrap px-3 py-2 text-right">{problem.index}</th>)}
              </tr>
            </thead>
            <tbody>
              {rows.map((row, i) => (
                <tr key={i} className="border-t border-border">
                  <td className="px-3 py-2 tabular-nums">{row.rank}</td>
                  <td className="px-3 py-2">{row.handles.map(handle => <div key={handle} className="flex flex-wrap items-baseline gap-x-2">
                    <strong className="font-semibold">{memberNames?.[handle] ?? handle}</strong>
                    {memberNames?.[handle] && <span className="text-text-secondary">{handle}</span>}
                  </div>)}</td>
                  <td className="px-3 py-2 tabular-nums">{row.points}</td>
                  {row.problemPoints.map((points, j) => <td key={j} className="px-3 py-2 text-right tabular-nums">{points}</td>)}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Pagination page={currentPage} totalPages={pages} onPageChange={setPage} />
    </>
  );
}

export function EditorialList({ contestId, files, renderAction }) {
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");

  async function download(file) {
    setBusy("download");
    setError("");
    try {
      const response = await downloadTeamTrainingEditorial(contestId, file.id);
      if (response?.status !== 200 || !(response.data instanceof Blob)) throw new Error();
      const href = URL.createObjectURL(response.data);
      const link = document.createElement("a");
      link.href = href;
      link.download = file.fileName;
      document.body.appendChild(link);
      link.click();
      link.remove();
      window.setTimeout(() => URL.revokeObjectURL(href), 1000);
    } catch {
      setError("无法下载题解，可能已被移除或没有权限");
    } finally {
      setBusy("");
    }
  }

  return <section className="grid min-w-0 gap-2 border-t border-border pt-3" aria-label="赛后题解">
    <h3 className="m-0 text-base font-semibold">赛后题解</h3>
    {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
    {files.length === 0 ? <p className="m-0 text-sm text-text-secondary">还没有题解。</p> :
      <ul className="m-0 grid list-none gap-2 p-0">
        {files.map(file => (
          <li key={file.id} className="flex flex-wrap items-center justify-between gap-2 rounded-ui border border-border bg-bg-primary p-2">
            <div className="min-w-0 break-words px-1 text-sm">
              <p className="m-0 font-semibold">{file.fileName}</p>
              <p className="m-0 text-text-secondary">{file.uploader} · {Math.max(1, Math.ceil(file.sizeBytes / 1024))} KiB</p>
            </div>
            <div className="flex flex-wrap gap-2">
              <button type="button" disabled={Boolean(busy)} className={BUTTON} onClick={() => download(file)}
                aria-label={"下载 " + file.fileName}><Download size={14} aria-hidden="true" />下载</button>
              {renderAction?.(file)}
            </div>
          </li>
        ))}
      </ul>}
  </section>;
}

function ResourcesPanel({ contestId, renderManagement }) {
  const [result, setResult] = useState(null);
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const reload = () => setRevision(value => value + 1);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError("");
    getTeamTrainingResources(contestId, controller.signal).then(response => {
      if (controller.signal.aborted) return;
      if (response?.code === 200 && response.data) setResult(response.data);
      else setError(response?.message || "无法加载训练赛资料");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法加载训练赛资料，请稍后重试");
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [contestId, revision]);

  return <div className="grid min-w-0 gap-4 pt-4" aria-busy={loading}>
    {loading && <p role="status" className="m-0 text-sm text-text-secondary">正在加载训练赛资料…</p>}
    {error && <div className="flex flex-wrap items-center gap-2">
      <p role="alert" className="m-0 text-sm text-error">{error}</p>
      <button type="button" className={BUTTON} onClick={reload}>重试</button>
    </div>}
    {result && <>
      <section className="grid min-w-0 gap-2 border-t border-border pt-3" aria-label="本站榜单">
        <h3 className="m-0 text-base font-semibold">本站榜单</h3>
        {result.standings ? <StandingsTable standings={result.standings} memberNames={result.memberNames} /> :
          <p className="m-0 text-sm text-text-secondary">暂未发布赛后成绩。</p>}
      </section>
      {renderManagement ? renderManagement({ contestId, result, reload, loading }) :
        <EditorialList contestId={contestId} files={result.editorials} />}
    </>}
  </div>;
}

export default function TeamTrainingResources({ contestId, renderManagement }) {
  const [open, setOpen] = useState(false);
  const panelId = "training-resources-" + contestId;
  return (
    <div className="min-w-0">
      <button type="button" className={BUTTON} aria-expanded={open} aria-controls={panelId} onClick={() => setOpen(value => !value)}>
        <BookOpen size={15} aria-hidden="true" />
        {open ? "收起详情" : renderManagement ? "成绩、现役考勤与题解" : "查看本站榜单与题解"}
      </button>
      <div id={panelId} hidden={!open}>
        {open && <ResourcesPanel contestId={contestId} renderManagement={renderManagement} />}
      </div>
    </div>
  );
}
