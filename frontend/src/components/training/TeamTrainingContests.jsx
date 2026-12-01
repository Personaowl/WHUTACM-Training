import { useEffect, useState } from "react";
import { ExternalLink, Link2, ListOrdered, Swords, Timer } from "lucide-react";
import { getTeamTrainingContests } from "../../api/contests";
import { useAuth } from "../../context/AuthContext";
import EmptyState from "../ui/EmptyState";
import Pagination from "../ui/Pagination";
import { ListSkeleton } from "../ui/Skeleton";
import TeamTrainingResources from "./TeamTrainingResources";
import { codeforcesContestUrl, codeforcesStandingsUrl, SECONDARY } from "./teamTrainingLinks";
import "./TeamTrainingContests.css";

function MatchLink({ href, icon: Icon, children }) {
  if (!href) return null;
  return <a className="training-match-link" href={href} target="_blank" rel="noopener noreferrer">
    <Icon size={17} aria-hidden="true" />
    <span>{children}</span>
    <ExternalLink className="training-match-external" size={14} aria-hidden="true" />
  </a>;
}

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
      else setError(response?.message || "无法加载校内训练赛");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法加载校内训练赛");
    });
    return () => controller.abort();
  }, [page, revision, retry, user?.id]);

  if (error) return <div className="flex flex-wrap items-center gap-3">
    <p role="alert" className="m-0 text-sm text-error">{error}</p>
    <button type="button" className={SECONDARY} onClick={() => setRetry(value => value + 1)}>重试</button>
  </div>;
  if (!view) return <ListSkeleton rows={2} />;
  if (!view.items.length) return <EmptyState title="暂无可查看的校内训练赛" />;

  return <div className="grid min-w-0 gap-3">
    {view.items.map(contest => {
      const standingsUrl = codeforcesStandingsUrl(contest.contestUrl);
      const contestUrl = codeforcesContestUrl(contest.contestUrl);
      return <article key={contest.id} className="training-match">
        <header className="training-match-header">
          <div className="training-match-identity">
            <span className="training-match-mark" aria-hidden="true"><Timer size={24} /></span>
            <div className="min-w-0">
              <p>Codeforces{contestUrl?.startsWith("https://codeforces.com/gym/") ? " Gym" : ""} · #{contest.contestId}</p>
              <h2>{contest.title}</h2>
            </div>
          </div>
          {renderActions?.(contest)}
        </header>
        <div className="training-match-links">
          <MatchLink href={contest.invitationUrl} icon={Link2}>邀请链接</MatchLink>
          <MatchLink href={contestUrl} icon={Swords}>比赛链接</MatchLink>
          <MatchLink href={standingsUrl} icon={ListOrdered}>CF 原榜单</MatchLink>
        </div>
        <TeamTrainingResources contestId={contest.id} standingsUrl={standingsUrl} renderManagement={renderManagement} />
      </article>;
    })}
    <Pagination page={view.page} totalPages={view.totalPages} onPageChange={onPageChange} />
  </div>;
}
