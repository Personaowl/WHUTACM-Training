import { useEffect, useState } from "react";
import { BookOpen, ChevronDown, Download, ExternalLink, FileDown, FileText, Table2 } from "lucide-react";
import { downloadTeamTrainingEditorial, getTeamTrainingResources } from "../../api/contests";
import IcpcStandingsTable from "./IcpcStandingsTable";
import { SECONDARY as BUTTON, TIME } from "./teamTrainingLinks";

const STANDINGS_FALLBACK = {
  NOT_SYNCED: "暂未同步赛后成绩。",
  RESYNC_REQUIRED: "旧榜单没有罚时明细，重新同步后才能展示。",
  NOT_ICPC: "CF 未提供此赛事的 ICPC 榜单。",
  INCOMPLETE: "罚时或单题明细不完整，本站暂不展示榜单。",
};

function PanelEmpty({ icon: Icon, children }) {
  return <p className="training-panel-empty"><Icon size={18} aria-hidden="true" />{children}</p>;
}

export function StandingsPanel({ result, standingsUrl, actions, feedback }) {
  const { standings, icpcStatus } = result;
  const available = icpcStatus === "AVAILABLE" && Boolean(standings?.rows.length);
  const emptyText = icpcStatus === "AVAILABLE" ? "未匹配到本站账号，请核对 CF 参赛账号和绑定。"
    : STANDINGS_FALLBACK[icpcStatus] || "暂未取得可核验的 ICPC 榜单。";
  return <section className="training-panel icpc-panel" aria-label="本站榜单">
    <header className="training-panel-heading">
      <div>
        <h3><Table2 size={18} aria-hidden="true" />本站榜单{available && <span className="icpc-format-label">ICPC</span>}</h3>
        <p>{standings ? "更新于 " + TIME.format(standings.syncedAtSeconds * 1000) : "成绩来自 Codeforces"}</p>
      </div>
      {actions}
    </header>
    {feedback}
    {available ? <IcpcStandingsTable standings={standings} memberNames={result.memberNames} practice={result.practice} /> :
      <div className="icpc-fallback">
        <PanelEmpty icon={Table2}>{emptyText}</PanelEmpty>
        {standingsUrl && <a className={BUTTON} href={standingsUrl} target="_blank" rel="noopener noreferrer">
          CF 原榜单 <ExternalLink size={14} aria-hidden="true" />
        </a>}
      </div>}
  </section>;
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
      <div><h3><FileText size={18} aria-hidden="true" />赛后题解</h3><p>已发布 {files.length} 份 · 下载后查看</p></div>
    </header>
    {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
    {files.length === 0 ? !upload && <PanelEmpty icon={FileText}>还没有发布题解。</PanelEmpty> :
      <ul className="training-editorial-list">
        {files.map(file => (
          <li key={file.id} className="training-editorial-row">
            <div className="training-editorial-identity">
              <span className="training-editorial-icon" aria-hidden="true"><FileDown size={19} /></span>
              <div className="min-w-0">
                <p className="training-editorial-name">{file.fileName}</p>
                <p className="training-editorial-meta">{file.uploader} · {Math.max(1, Math.ceil(file.sizeBytes / 1024))} KiB</p>
              </div>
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

function ResourcesPanel({ contestId, standingsUrl, renderManagement }) {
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
    {result && (renderManagement ? renderManagement({ contestId, standingsUrl, result, reload, loading }) : <>
      <StandingsPanel result={result} standingsUrl={standingsUrl} />
      <EditorialList contestId={contestId} files={result.editorials} />
    </>)}
  </div>;
}

export default function TeamTrainingResources({ contestId, standingsUrl, renderManagement }) {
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
        {open && <ResourcesPanel contestId={contestId} standingsUrl={standingsUrl} renderManagement={renderManagement} />}
      </div>
    </div>
  );
}
