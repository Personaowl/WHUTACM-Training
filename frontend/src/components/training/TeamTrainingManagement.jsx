import { useState } from "react";
import { RefreshCw, Upload } from "lucide-react";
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
    <label className="grid min-w-0 gap-1.5 text-sm font-semibold">选择题解文件
      <input type="file" accept=".pdf,.md,.markdown" required disabled={disabled} onChange={event => setFile(event.target.files?.[0] || null)}
        className="training-file-input" />
    </label>
    <button type="submit" disabled={disabled || !file} className={SECONDARY}>
      <Upload size={15} aria-hidden="true" />{uploading ? "上传中…" : "上传题解"}
    </button>
    <p className="training-upload-hint">支持 PDF、UTF-8 Markdown，单份最多 900 KiB。</p>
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
      if (!data.officialRows && !data.unofficialRows) return "已读取 CF 榜单，但未匹配到本站账号。";
      return `同步完成 · 正式 ${data.officialRows} 条，虚拟或赛外 ${data.unofficialRows} 条。`;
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
