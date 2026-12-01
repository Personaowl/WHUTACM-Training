import { useEffect, useState } from "react";
import { BookOpen, ChevronDown, Download, FileText, ListOrdered } from "lucide-react";
import { downloadTeamTrainingEditorial, getTeamTrainingResources } from "../../api/contests";
import Pagination from "../ui/Pagination";
import { SECONDARY as BUTTON, TIME } from "./teamTrainingLinks";

const PAGE_SIZE = 20;
const PARTICIPATION = { CONTESTANT: "正式参赛", OUT_OF_COMPETITION: "赛外参赛", VIRTUAL: "虚拟参赛" };

function PanelEmpty({ icon: Icon, children }) {
  return <p className="training-panel-empty"><Icon size={18} aria-hidden="true" />{children}</p>;
}

export function StandingsPanel({ result, actions, feedback }) {
  return <section className="training-panel" aria-label="本站榜单">
    <header className="training-panel-heading">
      <div>
        <h3><ListOrdered size={18} aria-hidden="true" />本站榜单</h3>
        <p>{result.standings ? "更新于 " + TIME.format(result.standings.syncedAtSeconds * 1000) : "成绩来自 Codeforces"}</p>
      </div>
      {actions}
    </header>
    {feedback}
    {result.standings ? <StandingsTable standings={result.standings} memberNames={result.memberNames} /> :
      <PanelEmpty icon={ListOrdered}>暂未同步赛后成绩。</PanelEmpty>}
  </section>;
}

function StandingsTable({ standings, memberNames }) {
  const [page, setPage] = useState(1);
  const pages = Math.max(1, Math.ceil(standings.rows.length / PAGE_SIZE));
  const currentPage = Math.min(page, pages);
  const rows = standings.rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  return (
    <>
      {!rows.length ? <PanelEmpty icon={ListOrdered}>未匹配到本站账号。可对照 CF 原榜单，确认参赛账号已在本站绑定。</PanelEmpty> : (
        <div tabIndex={0} role="region" aria-label="训练赛榜单（可横向滚动）" className="max-w-full overflow-x-auto rounded-ui border border-border bg-bg-primary">
          <table className="w-full border-collapse text-sm">
            <thead className="bg-bg-secondary">
              <tr>
                {["原排名", "本站成员 / CF 账号", "参赛类型", "总分"].map(title => <th key={title} scope="col" className="whitespace-nowrap px-3 py-2 text-left">{title}</th>)}
                {standings.problems.map((problem, i) => <th key={i} scope="col" title={problem.name} className="whitespace-nowrap px-3 py-2 text-right">{problem.index}</th>)}
              </tr>
            </thead>
            <tbody>
              {rows.map((row, i) => (
                <tr key={i} className="border-t border-border">
                  <td className="px-3 py-2 tabular-nums">{row.rank ?? "—"}</td>
                  <td className="px-3 py-2">{row.handles.map(handle => <div key={handle} className="flex flex-wrap items-baseline gap-x-2">
                    <strong className="font-semibold">{memberNames?.[handle] ?? handle}</strong>
                    {memberNames?.[handle] && memberNames[handle] !== handle && <span className="text-text-secondary">{handle}</span>}
                  </div>)}</td>
                  <td className="px-3 py-2"><span className="training-participation" data-type={row.participantType || "CONTESTANT"}>
                    {PARTICIPATION[row.participantType || "CONTESTANT"]}
                  </span></td>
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

export function EditorialList({ contestId, files, renderAction, upload }) {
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

  return <section className="training-panel" aria-label="赛后题解">
    <header className="training-panel-heading">
      <div><h3><FileText size={18} aria-hidden="true" />赛后题解</h3><p>已发布 {files.length} 份</p></div>
    </header>
    {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
    {files.length === 0 ? !upload && <PanelEmpty icon={FileText}>还没有发布题解。</PanelEmpty> :
      <ul className="m-0 grid list-none gap-2 p-0">
        {files.map(file => (
          <li key={file.id} className="flex flex-wrap items-center justify-between gap-2 rounded-ui border border-border bg-bg-primary p-2">
            <div className="min-w-0 break-all px-1 text-sm">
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
    {upload}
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

  return <div className="training-detail" aria-busy={loading}>
    {loading && <p role="status" className="m-0 text-sm text-text-secondary">正在加载训练赛资料…</p>}
    {error && <div className="flex flex-wrap items-center gap-2">
      <p role="alert" className="m-0 text-sm text-error">{error}</p>
      <button type="button" className={BUTTON} onClick={reload}>重试</button>
    </div>}
    {result && (renderManagement ? renderManagement({ contestId, result, reload, loading }) : <>
      <StandingsPanel result={result} />
      <EditorialList contestId={contestId} files={result.editorials} />
    </>)}
  </div>;
}

export default function TeamTrainingResources({ contestId, renderManagement }) {
  const [open, setOpen] = useState(false);
  const panelId = "training-resources-" + contestId;
  return (
    <div className="training-resources">
      <button type="button" className="training-detail-toggle" aria-expanded={open} aria-controls={panelId} onClick={() => setOpen(value => !value)}>
        <BookOpen size={17} aria-hidden="true" />
        <span>{open ? "收起详情" : renderManagement ? "成绩、现役考勤与题解" : "查看本站榜单与题解"}</span>
        <ChevronDown size={17} aria-hidden="true" />
      </button>
      <div id={panelId} hidden={!open}>
        {open && <ResourcesPanel contestId={contestId} renderManagement={renderManagement} />}
      </div>
    </div>
  );
}
