import { useState } from "react";
import { Upload } from "lucide-react";
import { removeTeamTrainingEditorial, syncTeamTrainingStandings, uploadTeamTrainingFile } from "../../api/contests";
import { EditorialList } from "./TeamTrainingResources";
import TeamTrainingAttendance from "./TeamTrainingAttendance";
import { SECONDARY } from "./teamTrainingLinks";

const MAX_BYTES = 900 * 1024;

function UploadForm({ label, fileLabel, accept, hint, busy, onUpload }) {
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
      <label className="grid min-w-0 gap-1 text-sm font-medium">{fileLabel}
        <input type="file" accept={accept} required disabled={busy} onChange={event => setFile(event.target.files?.[0] || null)}
          className="block min-h-11 w-full min-w-0 max-w-full rounded-ui border border-border bg-bg-primary p-2 text-sm" />
      </label>
      <p className="m-0 text-sm text-text-secondary">{hint}</p>
      <button type="submit" disabled={busy || !file} className={SECONDARY + " justify-self-start"}>
        <Upload size={14} aria-hidden="true" />{busy ? "请稍候…" : label}
      </button>
    </form>
  );
}

export default function TeamTrainingManagement({ contestId, result, reload, loading }) {
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const disabled = loading || busy;

  async function mutate(action, success, refreshAttendance = false) {
    if (disabled) return false;
    setBusy(true);
    setNotice("");
    setError("");
    try {
      const response = await action();
      if (response?.code !== 200) {
        setError(response?.message || "操作失败，请稍后重试");
        return false;
      }
      setNotice(success);
      reload();
      if (refreshAttendance) setRevision(value => value + 1);
      return true;
    } catch {
      setError("操作失败，请稍后重试");
      return false;
    } finally {
      setBusy(false);
    }
  }

  function upload(file, isStandings) {
    if (!file.size || file.size > MAX_BYTES) {
      setNotice("");
      setError("请选择非空且不超过 900 KiB 的文件");
      return false;
    }
    return mutate(() => uploadTeamTrainingFile(contestId, file, isStandings),
      isStandings ? "成绩已导入" : "题解已上传", isStandings);
  }

  return <div className="grid min-w-0 gap-4" aria-busy={busy}>
    {notice && <p role="status" className="m-0 text-sm text-success">{notice}</p>}
    {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
    <section className="grid min-w-0 gap-2 rounded-ui border border-border bg-bg-secondary p-3 sm:p-4" aria-label="更新成绩">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="m-0 text-base font-semibold">成绩管理</h3>
        <button type="button" className={SECONDARY} disabled={disabled || !result.syncConfigured}
          onClick={() => mutate(() => syncTeamTrainingStandings(contestId), "成绩已同步", true)}>同步 CF 成绩</button>
      </div>
      {!result.syncConfigured && <p className="m-0 text-sm text-text-secondary">未配置组织者的 CF API 凭据，可先手动导入。</p>}
      <details className="rounded-ui border border-border bg-bg-primary px-3">
        <summary className="cursor-pointer py-3 text-sm">手动导入榜单</summary>
        <div className="pb-3">
          <UploadForm label="导入榜单 JSON" fileLabel="选择榜单文件" accept=".json,application/json" busy={disabled}
            hint="请选择该场已结束赛事的完整 Codeforces 榜单 API 响应。导入成功会替换旧榜单。"
            onUpload={file => upload(file, true)} />
        </div>
      </details>
    </section>
    <TeamTrainingAttendance contestId={contestId} revision={revision} />
    <EditorialList contestId={contestId} files={result.editorials} renderAction={file =>
      file.canRemove && <button type="button" disabled={disabled} className={SECONDARY + " text-error"}
        onClick={() => { if (window.confirm("确定移除这份题解？")) mutate(
          () => removeTeamTrainingEditorial(contestId, file.id), "题解已移除"); }}>移除</button>
    } />
    <UploadForm label="上传题解" fileLabel="选择题解文件" accept=".pdf,.md,.txt" busy={disabled}
      hint="PDF、Markdown 或 UTF-8 TXT，单份最多 900 KiB。能查看这场比赛的成员都可下载。"
      onUpload={file => upload(file, false)} />
  </div>;
}
