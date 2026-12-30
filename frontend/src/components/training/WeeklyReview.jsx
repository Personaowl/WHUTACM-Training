import { useEffect, useState } from "react";
import { BarChart3, CalendarCheck2, ChevronDown, CircleCheckBig, ExternalLink, Mountain, Trophy } from "lucide-react";
import { getWeeklyReview } from "../../api/weeklyTraining";
import { pollSnapshot } from "../../utils/pollSnapshot";
import PlanButton from "./PlanButton";
import "./WeeklyReview.css";

const date = new Intl.DateTimeFormat("zh-CN", {
  month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit",
  hour12: false, timeZone: "Asia/Shanghai",
});
const stamp = seconds => date.format(seconds * 1000);
const signed = value => value > 0 ? "+" + value : String(value);
const labels = ["周一", "周二", "周三", "周四", "周五", "周六", "周日"];
const ranges = ["< 1200", "1200–1599", "1600–1999", "≥ 2000", "未定级"];

function Metric({ icon: Icon, label, value, previous, unit }) {
  const diff = value != null && previous != null ? value - previous : null;
  return <div>
    <dt><Icon size={17} aria-hidden="true" />{label}</dt>
    <dd>{value ?? "—"}{value != null && <small>{unit}</small>}</dd>
    {diff != null && <span>较上周同期 <b>{diff === 0 ? "持平" : signed(diff)}</b></span>}
  </div>;
}

function Bars({ title, names, counts, visible = counts.length }) {
  const max = Math.max(1, ...counts);
  return <section>
    <h3>{title}</h3>
    <ul className="wr-bars">
      {names.map((name, i) => <li key={name}>
        <span>{name}</span>
        <div aria-hidden="true"><i style={{ width: counts[i] / max * 100 + "%" }} /></div>
        <b>{i < visible ? counts[i] : "—"}</b>
      </li>)}
    </ul>
  </section>;
}

function Practice({ data, plans, week }) {
  const [added, setAdded] = useState({});
  const rate = data.submissions ? (100 * data.accepted / data.submissions).toFixed(1) + "%" : "—";
  const days = Math.floor((data.syncedAt - Date.parse(week + "T00:00:00+08:00") / 1000) / 86400) + 1;
  return <>
    <h3>Codeforces 做题分析</h3>
    <div className="wr-inline">
      <span>尝试 <b>{data.attempted}</b> 题</span>
      <span>提交 <b>{data.submissions}</b> 次</span>
      <span>AC <b>{data.accepted}</b> 次</span>
      <span>通过率 <b>{rate}</b></span>
      <span>平均难度 <b>{data.average ?? "—"}</b></span>
    </div>
    {data.solved > 0 && <>
      <div className="wr-plots">
        <Bars title="每日通过题数" counts={data.days} names={labels} visible={days} />
        <Bars title="通过题目难度" counts={data.difficulties} names={ranges} />
      </div>
      <p>每天和整周分别去重，跨天重复通过的题目整周只计一次。平均与最高难度不含未定级题。</p>
      {data.tags.length > 0 && <div className="wr-tags" aria-label="常练标签">
        {data.tags.map(tag => <span key={tag.name}>{tag.name} · {tag.count}</span>)}
      </div>}
    </>}
    {data.pending.length > 0 && <details className="wr-pending">
      <summary>本周尝试但未通过 · {data.pending.length} 题</summary>
      <ul className="wr-list">{data.pending.map(task => <li key={task.link}>
        <a href={task.link} target="_blank" rel="noreferrer">{task.index} · {task.title} <ExternalLink size={14} aria-hidden="true" /></a>
        <PlanButton task={task} state={added[task.link] ?? plans[task.link]} note="来自个人周训练小结"
          onAdded={(_, done) => setAdded(old => ({ ...old, [task.link]: done }))} />
      </li>)}</ul>
    </details>}
  </>;
}

function Contests({ board }) {
  return <section className="wr-races">
    <h3><Trophy size={17} aria-hidden="true" /> 参赛记录</h3>
    {!board.races.length && <p>{board.available ? "已同步榜单中未找到当前绑定账号的参赛记录。" : "所选时段暂无可用榜单。"}</p>}
    <ul className="wr-list">{board.races.map(race => <li key={race.platform + race.id}>
      <div>
        <small>{race.platform === "ATCODER" ? "AtCoder" : "Codeforces"} · {stamp(race.end)} 结束</small>
        <a href={race.url} target="_blank" rel="noreferrer">{race.name} <ExternalLink size={14} aria-hidden="true" /></a>
      </div>
      <div className="wr-inline">
        <b>#{race.rank}</b>
        {race.points != null && <span>{race.points} 分</span>}
        {race.solved != null && <span>得分题 {race.solved}/{race.problems}</span>}
        {race.performance != null && <span>Perf {race.performance}</span>}
        {race.delta != null && <b>Rating {signed(race.delta)}</b>}
      </div>
    </li>)}</ul>
    <p>按北京时间结束日期归周，仅统计已收录且匹配当前账号的公开榜单。{board.lastAttempt && " 最近检查 " + stamp(board.lastAttempt)}</p>
  </section>;
}

function Summary({ report, week }) {
  const { practice, previous, contests, priorContests, cfBound, atBound } = report;
  const last = practice?.partial || previous?.partial ? null : previous;
  const compared = !contests.missing && !priorContests.missing && priorContests.available > 0;
  if (!cfBound && !atBound) return <p>绑定 Codeforces 或 AtCoder 后可查看个人训练小结。</p>;
  return <>
    <dl className="wr-metrics">
      {cfBound && <Metric icon={CircleCheckBig} label="CF 通过题目" value={practice?.solved} previous={last?.solved} unit="题" />}
      <Metric icon={Trophy} label="已匹配比赛" value={contests.available ? contests.races.length : null}
        previous={compared ? priorContests.races.length : null} unit="场" />
      {cfBound && <>
        <Metric icon={Mountain} label="CF 最高难度" value={practice?.highest} previous={last?.highest} />
        <Metric icon={CalendarCheck2} label="CF 活跃天数" value={practice?.activeDays} previous={last?.activeDays} unit="天" />
      </>}
    </dl>
    <p className="wr-sync" role="status">{[
      !cfBound && "Codeforces 未绑定", !atBound && "AtCoder 未绑定",
      practice && "CF 更新于 " + stamp(practice.syncedAt),
      practice && report.until - practice.syncedAt > 1800 && "仅统计至上次同步",
      practice?.partial && "提交记录覆盖不完整",
      report.refreshing ? "正在同步 CF…" : cfBound && !practice && "该周暂无 CF 提交快照",
      contests.missing > 0 && contests.missing + " 场榜单暂不可用",
      !contests.available && "暂无可用榜单",
    ].filter(Boolean).join(" · ")}</p>
    <details className="wr-detail">
      <summary>做题与参赛明细 <ChevronDown size={18} aria-hidden="true" /></summary>
      {practice && <Practice data={practice} week={week} plans={report.plans} />}
      <Contests board={contests} />
    </details>
  </>;
}

export default function WeeklyReview({ week }) {
  const [report, setReport] = useState(null);
  const [error, setError] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => pollSnapshot(signal => getWeeklyReview(week, signal), data => {
    setReport(data);
    return data.refreshing;
  }, () => setError(true)), [week, retry]);
  return <section className="weekly-review rounded-2xl border border-border bg-bg-primary p-4 shadow-xs sm:px-6" aria-label="个人训练小结">
    <header className="wr-heading">
      <h2><BarChart3 aria-hidden="true" size={20} />个人训练小结</h2>
      <span>仅供复盘 · 不计入考核和积分</span>
    </header>
    {error && <p role="alert">暂时无法更新小结。<button type="button" className="button-ghost"
      onClick={() => { setError(false); setRetry(n => n+1); }}>重试</button></p>}
    {!report && !error && <p role="status">正在读取训练记录…</p>}
    {report && <Summary report={report} week={week} />}
  </section>;
}
