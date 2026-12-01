import { useRef, useState } from "react";
import { Flag, Plus } from "lucide-react";
import { deleteTeamTrainingContest } from "../../api/contests";
import TeamTrainingContests from "../../components/training/TeamTrainingContests";
import TeamTrainingContestEditor from "../../components/training/TeamTrainingContestEditor";
import TeamTrainingManagement from "../../components/training/TeamTrainingManagement";
import { PRIMARY, SECONDARY } from "../../components/training/teamTrainingLinks";
import PageHeading from "../../components/ui/PageHeading";

export default function AdminTeamTrainingPage() {
  const [page, setPage] = useState(1);
  const [revision, setRevision] = useState(0);
  const [editor, setEditor] = useState(null);
  const [removing, setRemoving] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const trigger = useRef(null);
  const createButton = useRef(null);

  function openEditor(event, contest) {
    trigger.current = event.currentTarget;
    setEditor(contest);
  }

  async function remove(contest) {
    if (removing || !window.confirm("确定移除这场训练赛及其本站成绩、题解？不会更改 Codeforces 上的比赛。")) return;
    setRemoving(true);
    setError("");
    setNotice("");
    try {
      const response = await deleteTeamTrainingContest(contest.id);
      if (response?.code !== 200) setError(response?.message || "移除失败");
      else {
        setNotice("训练赛已移除");
        setRevision(value => value + 1);
      }
    } catch {
      setError("暂时无法移除，请稍后重试");
    } finally {
      setRemoving(false);
    }
  }

  return <div className="stack-y-4">
    <header className="flex flex-wrap items-start justify-between gap-3">
      <div>
        <PageHeading icon={Flag} title="训练赛管理" />
        <p className="mt-2 mb-0 text-sm text-text-secondary">发布 CF 训练赛、同步结果、核对现役完成情况，并维护赛后题解。</p>
      </div>
      <button ref={createButton} type="button" className={PRIMARY} onClick={event => openEditor(event, {})}>
        <Plus size={17} aria-hidden="true" /> 创建训练赛
      </button>
    </header>
    {notice && <p role="status" className="m-0 text-sm text-success">{notice}</p>}
    {error && <p role="alert" className="m-0 text-sm text-error">{error}</p>}
    <TeamTrainingContests page={page} onPageChange={setPage} revision={revision}
      renderActions={contest => <div className="flex shrink-0 flex-wrap gap-2">
        <button type="button" className={SECONDARY} onClick={event => openEditor(event, contest)}>编辑</button>
        <button type="button" className={SECONDARY + " text-error"} disabled={removing} onClick={() => remove(contest)}>移除</button>
      </div>}
      renderManagement={props => <TeamTrainingManagement {...props} />} />
    {editor && <TeamTrainingContestEditor contest={editor} trigger={trigger} onClose={() => setEditor(null)} onSaved={created => {
      if (created) {
        trigger.current = createButton.current;
        setPage(1);
      }
      setEditor(null);
      setError("");
      setNotice(created ? "训练赛已发布" : "训练赛已更新");
      setRevision(value => value + 1);
    }} />}
  </div>;
}
