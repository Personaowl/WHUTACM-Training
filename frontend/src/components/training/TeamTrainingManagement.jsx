import { useState } from "react";
import { Paperclip, RefreshCw, Upload } from "lucide-react";
import { removeTeamTrainingEditorial, syncTeamTrainingStandings, uploadTeamTrainingEditorial } from "../../api/contests";
import { EditorialList, StandingsPanel } from "./TeamTrainingResources";
import TeamTrainingAttendance from "./TeamTrainingAttendance";
import { PRIMARY, SECONDARY } from "./teamTrainingLinks";

const MAX_BYTES = 900 * 1024;

function EditorialUpload({ disabled, uploading, onUpload }) {
  const [file, setFile] = useState(null);
  return <form className="training-editorial-upload" onSubmit={async event => {
    event.preventDefault();
    const form = event.currentTarget;
    if (file && await onUpload(file)) {
      form.reset();
      setFile(null);
    }
  }}>
    <div className="training-upload-copy">
      <strong>添加题解</strong>
      <p>PDF 或 Markdown · 单份最多 900 KiB</p>
    </div>
    <label className="training-file-picker" data-disabled={disabled}>
      <input type="file" aria-label="选择题解文件" accept=".pdf,.md,.markdown" required disabled={disabled}
        onChange={event => setFile(event.target.files?.[0] || null)} className="sr-only" />
      <Paperclip size={16} aria-hidden="true" />
      <span title={file?.name}>{file?.name || "选择文件"}</span>
    </label>
    <button type="submit" disabled={disabled || !file} className={SECONDARY}>
      <Upload size={15} aria-hidden="true" />{uploading ? "上传中…" : "上传题解"}
    </button>
  </form>;
}

export default function TeamTrainingManagement({ contestId, standingsUrl, result, reload, loading }) {
  const [busy, setBusy] = useState("");
  const [feedback, setFeedback] = useState(null);
  const [revision, setRevision] = useState(0);
  const disabled = loading || Boolean(busy);

  async function mutate(section, action, success) {
    if (disabled) return false;
    setBusy(section);
    setFeedback(null);
    try {
      const response = await action();
      if (response?.code !== 200) {
        setFeedback({ section, error: true, text: response?.message || "操作失败，请稍后重试" });
        return false;
      }
      setFeedback({ section, text: success(response.data) });
      reload();
      if (section === "sync") setRevision(value => value + 1);
      return true;
    } catch {
      setFeedback({ section, error: true, text: "操作失败，请稍后重试" });
      return false;
    } finally {
      setBusy("");
    }
  }

  function sync() {
    return mutate("sync", () => syncTeamTrainingStandings(contestId), data => {
      if (!data) return "榜单已更新，请查看同步结果。";
      if (!data.matchedRows) return "已读取 CF 榜单，但未匹配到本站账号。";
      const practiceNote = data.practiceStatus === "UNAVAILABLE" ? "补题暂未取得。" :
        data.practiceStatus === "PARTIAL" ? "补题只同步到部分提交。" : "";
      return `同步完成 · 匹配 ${data.matchedRows} 条参赛记录。${practiceNote}`;
    });
  }

  function upload(file) {
    if (!/\.(pdf|md|markdown)$/i.test(file.name) || !file.size || file.size > MAX_BYTES) {
      setFeedback({ section: "editorial", error: true, text: "请选择非空且不超过 900 KiB 的 PDF 或 Markdown。" });
      return false;
    }
    return mutate("editorial", () => uploadTeamTrainingEditorial(contestId, file), () => "题解已上传");
  }

  function notice(section) {
    if (feedback?.section !== section) return null;
    return <p className="training-feedback" data-error={Boolean(feedback.error)} role={feedback.error ? "alert" : "status"}>
      {feedback.text}
    </p>;
  }

  return <>
    <StandingsPanel result={result} standingsUrl={standingsUrl}
      actions={<button type="button" className={PRIMARY} disabled={disabled || !result.syncConfigured} onClick={sync}>
        <RefreshCw size={16} aria-hidden="true" />{busy === "sync" ? "同步中…" : "同步 CF 成绩"}
      </button>}
      feedback={<>{notice("sync")}{!result.syncConfigured &&
        <p className="training-feedback">尚未配置组织者的 Codeforces API 凭据。</p>}</>} />
    <TeamTrainingAttendance contestId={contestId} revision={revision} />
    <EditorialList contestId={contestId} files={result.editorials}
      renderAction={file => file.canRemove && <button type="button" disabled={disabled} className={SECONDARY + " text-error"}
        onClick={() => { if (window.confirm("确定移除这份题解？")) mutate(
          "editorial", () => removeTeamTrainingEditorial(contestId, file.id), () => "题解已移除"); }}>移除</button>}
      upload={<>{notice("editorial")}<EditorialUpload disabled={disabled} uploading={busy === "editorial"} onUpload={upload} /></>} />
  </>;
}
