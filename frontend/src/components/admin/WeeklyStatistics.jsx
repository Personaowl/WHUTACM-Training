import { useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { ArrowUpRight, CalendarCheck2, ClipboardCheck, Trophy, X } from "lucide-react";
import { trainingSummary } from "../../utils/trainingSummary";
import { REVIEW_LABELS } from "../../utils/trainingWeek";
import { TrainingStatus } from "../training/WeeklyTrainingDetails";

export default function WeeklyStatistics({ report }) {
  const stats = trainingSummary(report.members);
  const total = stats.rows.length;
  const done = stats.onTime + stats.makeup;
  const sections = [
    {
      key: "daily", title: "每日一题", icon: CalendarCheck2, tone: "bg-tone-mint text-success",
      value: done, unit: `/ ${done + stats.missing + stats.pending} 人天`,
      hint: `按时 ${stats.onTime} · 补交 ${stats.makeup} · 漏交 ${stats.missing}`,
      detail: `统计至所选周末或今天，每人每天最多计一次。今日待完成 ${stats.pending} 人，不计漏交。`,
      filter: "只看漏交", matches: row => row.missing.length > 0,
    },
    {
      key: "abc", title: "每周一赛 · ABC", icon: Trophy, tone: "bg-tone-amber text-warning",
      value: stats.abc, unit: `/ ${total - stats.exemptABC - stats.optionalABC} 人达标`,
      hint: `已豁免 ${stats.exemptABC} · 无需参加 ${stats.optionalABC}`,
      detail: "按场次开赛时间归周，任一场达标即可。应参加人数不含豁免及无需参加者，未同步不算缺席。",
      filter: "只看待跟进", matches: row => !["COMPLETED", "EXEMPT", "NOT_REQUIRED"].includes(row.member.contestStatus),
    },
    {
      key: "week", title: "周训练结果", icon: ClipboardCheck, tone: "bg-tone-blue text-ink-blue",
      value: stats.complete, unit: `/ ${total - stats.exempt} 人达标`,
      hint: `未达标 ${stats.incomplete} · 豁免 ${stats.exempt} · 待审核 ${stats.review}`,
      detail: "每日一题完成 7 天即达标，含补交。每周一赛不影响周结果。人工调整优先，周豁免不计入应达标人数。",
      filter: "只看待审核", matches: row => row.member.explanation.reviewStatus === "PENDING",
    },
  ].filter(section => section.key !== "abc" || report.abcEnabled);
  return (
    <section aria-label="周训练统计明细" className={`grid gap-3 ${report.abcEnabled ? "lg:grid-cols-3" : "lg:grid-cols-2"}`}>
      {sections.map(section => <StatisticsCard key={section.key} section={section} report={report} rows={stats.rows} />)}
    </section>
  );
}

function StatisticsCard({ section, report, rows }) {
  const [filtered, setFiltered] = useState(false);
  const visible = filtered ? rows.filter(section.matches) : rows;
  const Icon = section.icon;
  return (
    <Dialog.Root onOpenChange={() => setFiltered(false)}>
      <Dialog.Trigger asChild>
        <button type="button" className="group rounded-2xl border border-border bg-bg-primary p-5 text-left text-text-primary shadow-xs transition-colors hover:border-ink-blue focus-visible:outline-2 focus-visible:outline-ink-blue">
          <span className="flex items-center gap-2 text-sm font-bold">
            <span className={`grid size-9 place-items-center rounded-xl ${section.tone}`}><Icon size={18} aria-hidden="true" /></span>
            {section.title}
            <ArrowUpRight className="ml-auto text-text-secondary group-hover:text-ink-blue" size={18} aria-hidden="true" />
          </span>
          <span className="mt-3 flex flex-wrap items-baseline gap-2 text-sm text-text-secondary">
            <strong className="text-3xl tabular-nums text-text-primary">{section.value}</strong>{section.unit}
          </span>
          <span className="mt-2 block text-sm text-text-secondary">{section.hint}</span>
        </button>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-[80] bg-black/45" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-[81] max-h-[90dvh] w-[calc(100vw-2rem)] max-w-3xl -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-2xl border border-border bg-bg-primary text-text-primary shadow-xl">
          <header className="border-b border-border p-4 sm:p-6">
            <div className="flex items-center justify-between gap-2">
              <Dialog.Title className="m-0 text-xl font-bold">{section.title}</Dialog.Title>
              <Dialog.Close aria-label="关闭统计" className="grid size-11 shrink-0 place-items-center rounded-xl border border-border hover:bg-bg-secondary"><X size={18} /></Dialog.Close>
            </div>
            <Dialog.Description className="m-0 mt-2 text-sm leading-6 text-text-secondary">
              {report.weekStart} — {report.weekEnd} · {section.detail}
            </Dialog.Description>
            <div className="mt-3 flex flex-wrap items-center justify-between gap-2 text-sm">
              <strong>{section.hint}</strong>
              <button type="button" aria-pressed={filtered} onClick={() => setFiltered(!filtered)}
                className="min-h-11 rounded-xl border border-border px-3 font-bold text-ink-blue hover:bg-bg-secondary aria-pressed:bg-tone-blue">
                {filtered ? "显示全部" : section.filter} · {visible.length} 人
              </button>
            </div>
          </header>
          <ul className="m-0 list-none divide-y divide-border p-0">
            {visible.map(row => (
              <li key={row.member.userId} className="grid gap-2 px-4 py-4 text-sm sm:grid-cols-[minmax(0,1fr)_2fr] sm:px-6">
                <div className="min-w-0 [overflow-wrap:anywhere]">
                  <strong>{row.member.realName || row.member.displayName || row.member.username}</strong>
                  {row.member.username && <span className="block text-xs text-text-secondary">@{row.member.username}</span>}
                </div>
                <RowDetails type={section.key} row={row} />
              </li>
            ))}
          </ul>
          {!visible.length && <p role="status" className="p-6 text-center text-sm text-text-secondary">{rows.length ? "没有符合筛选条件的队员" : "该周暂无训练成员"}</p>}
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function RowDetails({ type, row }) {
  const { member, onTime, makeup, makeupCount, missing, points } = row;
  if (type === "daily") return (
    <div className="space-y-1">
      <div>按时 {onTime.length} 天 · 补交 {makeupCount} 题 · {points.toLocaleString()} 分</div>
      {!!makeup.length && <div className="text-ink-blue">补齐考勤：{makeup.join("、")}</div>}
      {!!missing.length && <div className="text-error">漏交：{missing.join("、")}</div>}
      {row.todayPending && <div className="text-text-secondary">今日待完成</div>}
    </div>
  );
  if (type === "abc") return (
    <div className="space-y-1">
      <TrainingStatus status={member.contestStatus} />
      {!member.contests.length && <span className="ml-2 text-text-secondary">尚无已同步场次</span>}
      {member.contests.map(race => (
        <div key={race.contestId} className="flex flex-wrap items-center gap-2 text-text-secondary">
          <a href={race.url} target="_blank" rel="noreferrer" className="font-bold text-ink-blue hover:underline">{race.contestId}</a>
          赛时 AC {race.acCount ?? "—"}{member.contests.length > 1 && <TrainingStatus status={race.status} />}
        </div>
      ))}
    </div>
  );
  return (
    <div className="space-y-1">
      <div className="flex flex-wrap items-center gap-2">
        <TrainingStatus status={member.effectiveStatus} />
        {member.manualStatus !== "AUTO" && "人工调整"}
        <span className="text-text-secondary">{REVIEW_LABELS[member.explanation.reviewStatus]}</span>
      </div>
      <div>每日题 {member.dailyCompletedDays}/7 天</div>
    </div>
  );
}
