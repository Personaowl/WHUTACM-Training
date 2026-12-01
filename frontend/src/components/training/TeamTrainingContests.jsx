import { useEffect, useState } from "react";
import { ExternalLink } from "lucide-react";
import { getTeamTrainingContests } from "../../api/contests";
import { useAuth } from "../../context/AuthContext";
import EmptyState from "../ui/EmptyState";
import Pagination from "../ui/Pagination";
import { ListSkeleton } from "../ui/Skeleton";
import TeamTrainingResources from "./TeamTrainingResources";
import { codeforcesStandingsUrl, PRIMARY, SECONDARY, TIME } from "./teamTrainingLinks";

export default function TeamTrainingContests({ page, onPageChange, revision = 0, renderActions, renderManagement }) {
  const { user } = useAuth();
  const [result, setResult] = useState(null);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  const view = result?.userId === user?.id ? result?.data : null;

  useEffect(() => {
    const controller = new AbortController();
    setError("");
    getTeamTrainingContests(page, controller.signal).then(response => {
      if (controller.signal.aborted) return;
      if (response?.code === 200 && response.data) setResult({ userId: user?.id, data: response.data });
      else setError(response?.message || "无法加载队内训练赛");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法加载队内训练赛");
    });
    return () => controller.abort();
  }, [page, revision, retry, user?.id]);

  if (error) return <div className="flex flex-wrap items-center gap-3">
    <p role="alert" className="m-0 text-sm text-error">{error}</p>
    <button type="button" className={SECONDARY} onClick={() => setRetry(value => value + 1)}>重试</button>
  </div>;
  if (!view) return <ListSkeleton rows={2} />;
  if (!view.items.length) return <EmptyState title="暂无可查看的队内训练赛" />;

  return <div className="grid min-w-0 gap-3">
    {view.items.map(contest => {
      const standingsUrl = codeforcesStandingsUrl(contest.contestUrl);
      return <article key={contest.id} className="grid min-w-0 gap-4 rounded-ui border border-border bg-bg-primary p-4 sm:p-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 className="m-0 break-words text-lg font-bold">{contest.title}</h2>
            <p className="mt-1 mb-0 text-sm text-text-secondary">
              Codeforces #{contest.contestId}
              {contest.startsAtSeconds != null && <> · <time dateTime={new Date(contest.startsAtSeconds * 1000).toISOString()}>
                {TIME.format(contest.startsAtSeconds * 1000)}
              </time></>}
              {renderActions && (contest.teamOnly ? " · 现役与管理员可见" : " · 所有登录用户可见")}
            </p>
            {contest.note && <p className="mt-2 mb-0 whitespace-pre-wrap break-words text-sm">{contest.note}</p>}
          </div>
          {renderActions?.(contest)}
        </div>
        <div className="flex flex-wrap items-start gap-2">
          <a className={PRIMARY} href={contest.invitationUrl} target="_blank" rel="noopener noreferrer">
            接受邀请 <ExternalLink size={14} aria-hidden="true" />
          </a>
          <a className={SECONDARY} href={contest.contestUrl} target="_blank" rel="noopener noreferrer">
            打开比赛 <ExternalLink size={14} aria-hidden="true" />
          </a>
          {standingsUrl && <a className={SECONDARY} href={standingsUrl} target="_blank" rel="noopener noreferrer">
            CF 原榜单 <ExternalLink size={14} aria-hidden="true" />
          </a>}
        </div>
        <TeamTrainingResources contestId={contest.id} renderManagement={renderManagement} />
      </article>;
    })}
    <Pagination page={view.page} totalPages={view.totalPages} onPageChange={onPageChange} />
  </div>;
}
