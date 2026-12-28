import { useEffect, useState } from "react";
import { ArrowRight, Check, ChevronDown, ExternalLink, ListChecks, Plus, Trophy } from "lucide-react";
import { getContestReview } from "../../api/contests";
import { saveUpsolvePlan } from "../../api/upsolve";
import { requireUpsolveData } from "../../utils/upsolve";
import { ratingBand } from "../../utils/ratingPalette";
import { themeInk } from "../../utils/themeColor";
import { archiveCellView } from "./icpcStandings";
import "./ContestReview.css";

export default function ContestReview({ contest }) {
  const [panel, setPanel] = useState(null);
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const { platform, contestId, url } = contest;
  const board = platform === "CODEFORCES" || platform === "ATCODER";
  const open = !!panel;
  useEffect(() => {
    if (!open) return;
    const controller = new AbortController();
    setError("");
    getContestReview(platform, contestId, controller.signal).then(response => {
      if (!controller.signal.aborted) setData(requireUpsolveData(response));
    }).catch(e => {
      if (!controller.signal.aborted) setError(e.message || "赛后数据暂时无法读取");
    });
    return () => controller.abort();
  }, [platform, contestId, open]);

  function toggle(key) {
    if (panel === key) setData(null);
    setPanel(panel === key ? null : key);
  }

  return <div className="contest-review">
    <div className="review-actions">
      <button type="button" aria-expanded={panel === "problems"} onClick={() => toggle("problems")}>
        <ListChecks size={16} />比赛题目<ChevronDown size={15} />
      </button>
      {board && <>
        <button type="button" aria-expanded={panel === "board"} onClick={() => toggle("board")}>
          <Trophy size={15} />本站榜单<ChevronDown size={15} />
        </button>
        <a href={url + "/standings"} target="_blank" rel="noreferrer">原榜单 <ExternalLink size={14} /></a>
      </>}
    </div>
    {open && (error ? <p role="alert" className="text-error">{error}</p>
      : !data ? <p role="status">正在读取赛后数据…</p>
      : panel === "board" ? <Board contest={contest} data={data} />
      : <Problems contest={contest} data={data} onAdded={(index, done) =>
          setData(old => old && ({ ...old, plans: { ...old.plans, [index]: done } }))} />)}
  </div>;
}

function Problems({ contest, data, onAdded }) {
  const own = data.rows.find(row => row.score.handle.toLowerCase() === data.myHandle?.toLowerCase());
  if (!data.problems.length) return <p role="status">暂未同步到公开题目，可先前往比赛查看。</p>;
  return <ul className="review-problems">
    {data.problems.map((task, i) => <li key={task.index}>
      <span className="review-index">{task.index}</span>
      <div className="min-w-0 flex-1">
        <a href={task.link} target="_blank" rel="noreferrer">{task.title} <ExternalLink size={13} /></a>
        {task.rating != null && <strong className="ml-2 text-sm" style={{ color: themeInk(ratingBand("codeforces", task.rating)?.ink) }}>{task.rating}</strong>}
        {contest.platform === "CODEFORCES" && own?.score.scores[i] > 0 &&
          <small className="block text-success">赛时得分 {own.score.scores[i]}</small>}
      </div>
      <PlanButton contest={contest} task={task} state={data.plans[task.index]} onAdded={onAdded} />
    </li>)}
  </ul>;
}

function PlanButton({ contest, task, state, onAdded }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function add() {
    setBusy(true);
    setError("");
    try {
      const response = await saveUpsolvePlan(null, {
        link: task.link, title: (task.index + ". " + task.title).slice(0, 255),
        note: ("来自比赛：" + contest.name).slice(0, 1000),
      });
      if (response?.code === 409) return onAdded(task.index, false);
      const saved = requireUpsolveData(response);
      onAdded(task.index, saved.completed);
    } catch (e) {
      setError(e.message || "添加失败，请重试");
    } finally {
      setBusy(false);
    }
  }
  if (state != null) return <span role="status" className="inline-flex items-center gap-1 text-success">
    <Check size={15} />{state ? "计划已完成" : "已加入计划"}
  </span>;
  return <div className="max-w-[44%] text-right">
    <button type="button" className="review-add" disabled={busy} onClick={add}>
      <Plus size={14} />{busy ? "添加中…" : "加入补题"}
    </button>
    {error && <small role="alert" className="block text-error">{error}</small>}
  </div>;
}

function atCoderInk(value) {
  const band = ratingBand("atcoder", Math.max(0, value));
  return band ? `light-dark(${band.ink}, color-mix(in srgb, ${band.background} 75%, #fff))` : undefined;
}

function AtCoderResult({ score }) {
  const { oldRating, newRating, performance } = score;
  const rated = oldRating != null && newRating != null;
  const delta = rated ? newRating - oldRating : null;
  // Unrated results can carry a placeholder zero. A rated zero is a real performance.
  const showPerformance = performance != null && (rated || performance !== 0);
  return <>
    <td>{showPerformance ?
      <strong className="review-perf" style={{ color: atCoderInk(performance) }}>{performance}</strong> : "—"}
    </td>
    {rated ? <>
      <td>
        <span className="review-rating">
          <span style={{ color: atCoderInk(oldRating) }}>{oldRating}</span>
          <ArrowRight size={15} aria-label="变为" />
          <strong style={{ color: atCoderInk(newRating) }}>{newRating}</strong>
        </span>
      </td>
      <td><span className={`review-delta ${delta > 0 ? "text-success" : delta < 0 ? "text-error" : ""}`}>
        {delta > 0 ? "+" : ""}{delta}
      </span></td>
    </> : <td colSpan={2} className="text-text-secondary">未计分</td>}
  </>;
}

function Board({ contest, data }) {
  const cf = contest.platform === "CODEFORCES";
  const icpc = cf && contest.type === "ICPC";
  if (!data.standingsReady) return <p role="status">暂未取得公开成绩，可前往原榜单查看。</p>;
  if (!data.rows.length) return <p role="status">本场暂无匹配本站绑定账号的参赛记录。</p>;
  return <>
    <p>本站 {data.rows.length} 人 · 保留原榜排名{!cf ? "，仅列公开赛后成绩"
      : data.rows.some(row => row.score.problemResults?.length)
        ? ` · ${icpc ? "+ 表示通过，下方为用时" : "得分下方为用时"}（时:分） · −n 表示错误提交次数`
        : " · 仅有赛时得分，重新同步后可查看用时"}</p>
    <div className="review-scroll" tabIndex={0} role="region" aria-label="本站参赛成绩">
      <table className={cf ? "review-cf" : "review-atcoder"}>
        <thead><tr><th>原排名</th><th>本站成员</th>
          {cf ? <>
            <th>{icpc ? "通过" : "总分"}</th>{icpc && <th>罚时<small>分钟</small></th>}
            {data.problems.map(t => <th key={t.index} scope="col" className="review-task">
              <a href={t.link} target="_blank" rel="noreferrer" title={t.title}>{t.index}</a>
              {!icpc && t.maxPoints > 0 && <small>{t.maxPoints}</small>}
            </th>)}
          </> : <><th>Performance</th><th>Rating<small>赛前 → 赛后</small></th><th>变化</th></>}
        </tr></thead>
        <tbody>{data.rows.map(({ userId, name, score }) => {
          const self = score.handle.toLowerCase() === data.myHandle?.toLowerCase();
          return <tr key={userId} className={self ? "review-self" : undefined}>
            <td>#{score.rank}</td>
            <th scope="row">
              {cf ? name : <a href={`https://atcoder.jp/users/${encodeURIComponent(score.handle)}`}
                target="_blank" rel="noreferrer" title={`AtCoder · ${score.handle}`}
                style={{ color: score.newRating == null ? undefined : atCoderInk(score.newRating) }}>
                {name} <ExternalLink size={12} aria-hidden="true" />
              </a>}
              {name !== score.handle && <small>{score.handle}</small>}
            </th>
            {cf ? <>
              <td className="review-total">{score.points}</td>{icpc && <td>{score.penalty ?? "—"}</td>}
              {data.problems.map((task, i) => {
                const cell = archiveCellView(score.scores[i], task.maxPoints, score.problemResults?.[i], icpc);
                return <td key={task.index} className="review-task" title={cell.label} aria-label={cell.label}>
                  <strong data-tone={cell.tone}>{cell.mark}</strong>
                  {cell.time && <small>{cell.time}</small>}
                </td>;
              })}
            </> : <AtCoderResult score={score} />}
          </tr>;
        })}</tbody>
      </table>
    </div>
  </>;
}
