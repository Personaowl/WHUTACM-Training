import { useEffect, useState } from "react";
import { BookOpen, Download, Upload } from "lucide-react";
import {
  downloadTeamTrainingEditorial, getTeamTrainingResources, removeTeamTrainingEditorial,
  syncTeamTrainingStandings, uploadTeamTrainingFile,
} from "../../api/contests";
import Pagination from "../ui/Pagination";

const BUTTON = "inline-flex min-h-11 items-center justify-center gap-1.5 rounded-ui border border-border bg-white px-3 py-2 text-sm font-semibold text-text-primary hover:bg-bg-secondary disabled:opacity-50";
const MAX_BYTES = 900 * 1024;
const TIME = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short" });
const PAGE_SIZE = 20;

function StandingsTable({ standings }) {
  const [page, setPage] = useState(1);
  const pages = Math.max(1, Math.ceil(standings.rows.length / PAGE_SIZE));
  const currentPage = Math.min(page, pages);
  const rows = standings.rows.slice((currentPage - 1) * PAGE_SIZE, currentPage * PAGE_SIZE);
  return (
    <>
      <p className="m-0 text-sm text-text-secondary">更新于 {TIME.format(standings.syncedAtSeconds * 1000)} · 仅正式参赛且已绑定 CF 的成员，名次为原榜单名次。</p>
      {!rows.length ? <p className="m-0 text-sm">榜单已读取，未匹配到本站队员。</p> : (
        <div tabIndex={0} role="region" aria-label="训练赛榜单（可横向滚动）" className="max-w-full overflow-x-auto rounded-ui border border-border bg-white">
          <table className="w-full border-collapse text-sm">
            <thead className="bg-bg-secondary">
              <tr>
                {["名次", "CF 账号", "总分"].map(title => <th key={title} scope="col" className="whitespace-nowrap px-3 py-2 text-left">{title}</th>)}
                {standings.problems.map((problem, i) => <th key={i} scope="col" title={problem.name} className="whitespace-nowrap px-3 py-2 text-right">{problem.index}</th>)}
              </tr>
            </thead>
            <tbody>
              {rows.map((row, i) => (
                <tr key={i} className="border-t border-border">
                  <td className="px-3 py-2 tabular-nums">{row.rank}</td>
                  <td className="px-3 py-2">{row.handles.join("、")}</td>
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

function UploadForm({ label, accept, hint, busy, onUpload }) {
  const [file, setFile] = useState(null);
  return (
    <form className="grid gap-2" onSubmit={async event => {
      event.preventDefault();
      const form = event.currentTarget;
      if (file && await onUpload(file)) {
        form.reset();
        setFile(null);
      }
    }}>
      <label className="grid min-w-0 gap-1 text-sm font-medium">{label}
        <input type="file" accept={accept} required disabled={busy} onChange={event => setFile(event.target.files?.[0] || null)}
          className="block min-h-11 w-full min-w-0 max-w-full rounded-ui border border-border bg-white p-2 text-sm" />
      </label>
      <p className="m-0 text-sm text-text-secondary">{hint}</p>
      <button type="submit" disabled={busy || !file} className={BUTTON + " justify-self-start"}>
        <Upload size={14} aria-hidden="true" />{busy ? "请稍候…" : label}
      </button>
    </form>
  );
}

function ResourcesPanel({ contestId, isAdmin }) {
  const [result, setResult] = useState(null);
  const [revision, setRevision] = useState(0);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState("");
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [loadError, setLoadError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError("");
    getTeamTrainingResources(contestId, controller.signal).then(response => {
      if (controller.signal.aborted) return;
      if (response?.code === 200 && response.data) setResult(response.data);
      else setLoadError(response?.message || "无法加载训练赛资料");
    }).catch(() => {
      if (!controller.signal.aborted) setLoadError("无法加载训练赛资料，请稍后重试");
    }).finally(() => {
      if (!controller.signal.aborted) setLoading(false);
    });
    return () => controller.abort();
  }, [contestId, revision]);

  async function mutate(label, action, success) {
    setBusy(label);
    setNotice("");
    setError("");
    try {
      const response = await action();
      if (response?.code !== 200) {
        setError(response?.message || "操作失败，请稍后重试");
        return false;
      }
      setNotice(success);
      setRevision(value => value + 1);
      return true;
    } catch {
      setError("操作失败，请稍后重试");
      return false;
    } finally {
      setBusy("");
    }
  }

  function upload(file, isStandings) {
    setNotice("");
    if (!file.size || file.size > MAX_BYTES) {
      setError("请选择非空且不超过 900 KiB 的文件");
      return false;
    }
    return mutate("upload", () => uploadTeamTrainingFile(contestId, file, isStandings),
      isStandings ? "成绩已导入" : "题解已上传");
  }

  async function download(file) {
    setBusy("download");
    setError("");
    setNotice("");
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

  return (
    <div className="grid min-w-0 gap-4 pt-1" aria-busy={loading || Boolean(busy)}>
      {notice && <p role="status" className="m-0 text-sm text-success">{notice}</p>}
      {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
      {loading && <p role="status" className="m-0 text-sm text-text-secondary">正在加载训练赛资料…</p>}
      {loadError && <div className="flex flex-wrap items-center gap-2">
        <p role="alert" className="m-0 text-sm text-error">{loadError}</p>
        <button type="button" className={BUTTON} onClick={() => setRevision(value => value + 1)}>重试</button>
      </div>}
      {result && <>
        <section className="grid min-w-0 gap-2 border-t border-border pt-3" aria-label="赛后成绩">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h4 className="m-0 text-base font-semibold">赛后成绩</h4>
            {isAdmin && <button type="button" className={BUTTON} disabled={Boolean(busy) || !result.syncConfigured}
              onClick={() => mutate("sync", () => syncTeamTrainingStandings(contestId), "成绩已同步")}>
              {busy === "sync" ? "正在同步…" : "同步 CF 成绩"}
            </button>}
          </div>
          {isAdmin && !result.syncConfigured && <p className="m-0 text-sm text-text-secondary">服务器未配置组织者的 CF API 凭据。</p>}
          {result.standings ? <StandingsTable standings={result.standings} /> :
            <p className="m-0 text-sm text-text-secondary">暂未发布赛后成绩。</p>}
          {isAdmin && <details className="rounded-ui border border-border bg-white px-3">
            <summary className="cursor-pointer py-3 text-sm">手动导入榜单</summary>
            <div className="pb-3">
              <UploadForm label="导入榜单 JSON" accept=".json,application/json" busy={Boolean(busy)}
                hint="请选择该场比赛已结束的 Codeforces 榜单 API 响应。导入成功后会替换旧榜单。"
                onUpload={file => upload(file, true)} />
            </div>
          </details>}
        </section>
        <section className="grid min-w-0 gap-2 border-t border-border pt-3" aria-label="共享题解">
          <h4 className="m-0 text-base font-semibold">共享题解</h4>
          {result.editorials.length === 0 ? <p className="m-0 text-sm text-text-secondary">还没有题解。</p> :
            <ul className="m-0 grid list-none gap-2 p-0">
              {result.editorials.map(file => (
                <li key={file.id} className="flex flex-wrap items-center justify-between gap-2 rounded-ui border border-border bg-white p-2">
                  <div className="min-w-0 break-words px-1 text-sm">
                    <p className="m-0 font-semibold">{file.fileName}</p>
                    <p className="m-0 text-text-secondary">{file.uploader} · {Math.max(1, Math.ceil(file.sizeBytes / 1024))} KiB</p>
                  </div>
                  <div className="flex flex-wrap gap-2">
                    <button type="button" disabled={Boolean(busy)} className={BUTTON} onClick={() => download(file)}
                      aria-label={"下载 " + file.fileName}><Download size={14} aria-hidden="true" />下载</button>
                    {file.canRemove && <button type="button" disabled={Boolean(busy)} className={BUTTON}
                      onClick={() => { if (window.confirm("确定移除这份题解？")) mutate("remove",
                        () => removeTeamTrainingEditorial(contestId, file.id), "题解已移除"); }}>移除</button>}
                  </div>
                </li>
              ))}
            </ul>}
          <UploadForm label="上传题解" accept=".pdf,.md,.txt" busy={Boolean(busy)}
            hint="PDF、Markdown 或 UTF-8 TXT，单份最多 900 KiB。能查看这场比赛的人都可下载。"
            onUpload={file => upload(file, false)} />
        </section>
      </>}
    </div>
  );
}

export default function TeamTrainingResources({ contestId, isAdmin }) {
  const [open, setOpen] = useState(false);
  const panelId = "training-resources-" + contestId;
  return (
    <div className="min-w-0">
      <button type="button" className={BUTTON} aria-expanded={open} aria-controls={panelId} onClick={() => setOpen(value => !value)}>
        <BookOpen size={15} aria-hidden="true" />{open ? "收起成绩与题解" : "成绩与题解"}
      </button>
      <div id={panelId} hidden={!open}>
        {open && <ResourcesPanel contestId={contestId} isAdmin={isAdmin} />}
      </div>
    </div>
  );
}
