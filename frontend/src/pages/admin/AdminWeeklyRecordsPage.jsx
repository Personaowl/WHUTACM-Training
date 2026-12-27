import { useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { EyeOff, ShieldCheck, X } from "lucide-react";
import useWeeklyTraining from "../../hooks/useWeeklyTraining";
import WeekPicker from "../../components/training/WeekPicker";
import WeeklyTrainingDetails, {
  TrainingStatus,
} from "../../components/training/WeeklyTrainingDetails";
import WeeklyReviewForm from "../../components/training/WeeklyReviewForm";
import UserAvatar from "../../components/ui/UserAvatar";
import EmptyState from "../../components/ui/EmptyState";
import { REVIEW_LABELS } from "../../utils/trainingWeek";
import WeeklyStatistics from "../../components/admin/WeeklyStatistics";
import TrainingExportButton from "../../components/admin/TrainingExportButton";
import DailyPosterButton from "../../components/admin/DailyPosterButton";
import { weeklyRoster } from "../../utils/trainingSummary";

export default function AdminWeeklyRecordsPage() {
  const { report, loading, error, setWeek, reload, updateReport } =
    useWeeklyTraining(true);
  const [selectedId, setSelectedId] = useState(null);
  const [filter, setFilter] = useState("all");
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState("");
  const [activeOnly, setActiveOnly] = useState(false);
  const [hideRealNames, setHideRealNames] = useState(false);
  const members = weeklyRoster(report?.members ?? [], activeOnly, hideRealNames);
  const selected = members.find((member) => member.userId === selectedId);
  const visible = members.filter(
    (member) =>
      filter === "all" ||
      (filter === "pending"
        ? member.explanation.reviewStatus === "PENDING"
        : member.effectiveStatus === filter),
  );

  function changeWeek(week) {
    if (saving) return;
    setSelectedId(null);
    setNotice("");
    setWeek(week);
  }
  function saved(updated) {
    updateReport(updated);
    setNotice("处理结果已保存，选手可在自己的周记录中查看。");
  }

  return (
    <div className="stack-y-5">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="m-0 text-xl font-bold text-text-primary">
          周训练统计
        </h2>
        {report && !loading && !error && (
          <div className="flex flex-wrap items-center gap-2">
            <DailyPosterButton report={report} activeOnly={activeOnly} hideRealNames={hideRealNames} />
            <TrainingExportButton week={report.weekStart} activeOnly={activeOnly} hideRealNames={hideRealNames} />
          </div>
        )}
      </header>
      <WeekPicker
        report={report}
        loading={loading || saving}
        onChange={changeWeek}
        onReload={reload}
      />
      {error && (
        <div
          role="alert"
          className="rounded-xl bg-tone-danger p-4 text-sm text-error"
        >
          {error}
          <button type="button" onClick={reload} className="ml-3 underline">
            重试
          </button>
        </div>
      )}
      {notice && (
        <p
          role="status"
          className="rounded-xl bg-tone-mint p-3 text-sm text-success"
        >
          {notice}
        </p>
      )}
      {loading ? (
        <div
          role="status"
          className="h-80 animate-pulse rounded-2xl border border-border bg-bg-primary"
        >
          <span className="sr-only">正在加载周训练记录</span>
        </div>
      ) : (
        !error && (
          <>
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div role="group" aria-label="周报显示选项" className="flex flex-wrap gap-2">
                <ReportToggle icon={ShieldCheck} pressed={activeOnly} onChange={setActiveOnly}>仅现役队员</ReportToggle>
                <ReportToggle icon={EyeOff} pressed={hideRealNames} onChange={setHideRealNames}>隐藏真实姓名</ReportToggle>
              </div>
              <span role="status" className="text-sm text-text-secondary">
                {activeOnly ? "当前现役" : "本周名册"} · {members.length} 人{hideRealNames && " · 已隐藏校内资料"}
              </span>
            </div>
            <WeeklyStatistics report={{ ...report, members }} />
            <section className="overflow-hidden rounded-2xl border border-border bg-bg-primary shadow-xs">
              <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border p-4">
                <h3 className="m-0 text-base font-bold text-text-primary">
                  成员周训练明细 · {visible.length} / {members.length}
                </h3>
                <select
                  aria-label="筛选周训练状态"
                  value={filter}
                  onChange={(event) => setFilter(event.target.value)}
                  className="min-h-10 rounded-xl border border-border bg-bg-secondary px-3 text-sm text-text-primary"
                >
                  <option value="all">全部状态</option>
                  <option value="pending">待审核说明</option>
                  <option value="COMPLETED">已达标</option>
                  <option value="EXEMPT">已豁免</option>
                  <option value="INCOMPLETE">未达标</option>
                  <option value="IN_PROGRESS">进行中</option>
                </select>
              </div>
              {visible.length ? (
                <div className="overflow-x-auto">
                  <table className="w-full min-w-[850px] border-collapse text-sm">
                    <thead className="bg-bg-secondary text-left text-xs text-text-secondary">
                      <tr>
                        {[
                          "成员",
                          "每日一题",
                          ...(report.abcEnabled ? ["ABC（参考）"] : []),
                          "周状态",
                          "情况说明",
                          "操作",
                        ].map((label) => (
                          <th key={label} className="px-4 py-3">
                            {label}
                          </th>
                        ))}
                      </tr>
                    </thead>
                    <tbody>
                      {visible.map((member) => (
                        <tr
                          key={member.userId}
                          className="border-t border-border hover:bg-bg-secondary"
                        >
                          <td className="px-4 py-4">
                            <div className="flex items-center gap-3">
                              <UserAvatar user={member} size={36} />
                              <div>
                                <strong className="block text-text-primary">
                                  {member.displayName || member.username}
                                </strong>
                                {member.username && <small className="block text-text-secondary">
                                  @{member.username}
                                </small>}
                                {!hideRealNames && <small
                                  className="block max-w-60 truncate text-text-secondary"
                                  title={[
                                    member.realName,
                                    member.college,
                                    member.className,
                                  ]
                                    .filter(Boolean)
                                    .join(" · ")}
                                >
                                  {[
                                    member.realName,
                                    member.college,
                                    member.className,
                                  ]
                                    .filter(Boolean)
                                    .join(" · ")}
                                </small>}
                              </div>
                            </div>
                          </td>
                          <td className="px-4 py-4 font-bold text-text-primary">
                            {member.dailyCompletedDays} / 7 天
                            {member.days.some(day => day.makeupCount > 0) && (
                              <small className="block text-ink-blue">含补交 {member.days.reduce((sum, day) => sum + day.makeupCount, 0)} 题</small>
                            )}
                          </td>
                          {report.abcEnabled && <td className="px-4 py-4">
                            <TrainingStatus status={member.contestStatus} />
                          </td>}
                          <td className="px-4 py-4">
                            <TrainingStatus status={member.effectiveStatus} />
                            {member.manualStatus !== "AUTO" && (
                              <small className="mt-1 block text-text-secondary">
                                人工调整
                              </small>
                            )}
                          </td>
                          <td className="px-4 py-4">
                            <span
                              className={
                                member.explanation.reviewStatus === "PENDING"
                                  ? "font-bold text-warning"
                                  : "text-text-secondary"
                              }
                            >
                              {REVIEW_LABELS[member.explanation.reviewStatus]}
                            </span>
                          </td>
                          <td className="px-4 py-4">
                            <button
                              type="button"
                              onClick={() => {
                                setNotice("");
                                setSelectedId(member.userId);
                              }}
                              className="min-h-9 rounded-xl border border-border px-3 text-xs font-bold text-ink-blue hover:bg-bg-secondary"
                            >
                              {member.explanation.reviewStatus === "PENDING"
                                ? "审核说明"
                                : "查看 / 调整"}
                            </button>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              ) : (
                <EmptyState
                  title="暂无符合条件的成员"
                  description="可以切换训练周或调整状态筛选。"
                />
              )}
            </section>
          </>
        )
      )}
      <Dialog.Root
        open={!!selected && !loading && !error}
        onOpenChange={(open) => {
          if (!saving && !open) setSelectedId(null);
        }}
      >
        <Dialog.Portal>
          <Dialog.Overlay className="fixed inset-0 z-[80] bg-[#081627]/45" />
          <Dialog.Content className="fixed left-1/2 top-1/2 z-[81] max-h-[92dvh] w-[calc(100vw-2rem)] max-w-4xl -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-2xl border border-border bg-bg-primary p-4 shadow-xl sm:p-6">
            <div className="mb-2 flex items-start justify-between gap-3">
              <Dialog.Title className="m-0 text-xl font-bold text-text-primary">
                {selected?.realName ||
                  selected?.displayName ||
                  selected?.username}{" "}
                · 周训练记录
              </Dialog.Title>
              <Dialog.Close
                disabled={saving}
                aria-label="关闭成员周训练记录"
                className="rounded-xl p-2 text-text-secondary hover:bg-bg-secondary"
              >
                <X size={18} />
              </Dialog.Close>
            </div>
            <Dialog.Description className="mb-5 mt-0 text-sm text-text-secondary">
              {report?.weekStart} — {report?.weekEnd}{selected?.username && " · @" + selected.username}
            </Dialog.Description>
            {selected && (
              <>
                <WeeklyTrainingDetails member={selected} />
                {notice && (
                  <p role="status" className="text-sm text-success">
                    {notice}
                  </p>
                )}
                <WeeklyReviewForm
                  key={`${report.weekStart}-${selected.userId}-${selected.version}`}
                  week={report.weekStart}
                  member={selected}
                  onUpdated={saved}
                  onSavingChange={setSaving}
                  onReload={reload}
                />
              </>
            )}
          </Dialog.Content>
        </Dialog.Portal>
      </Dialog.Root>
    </div>
  );
}

function ReportToggle({ icon: Icon, pressed, onChange, children }) {
  return (
    <button type="button" aria-pressed={pressed} onClick={() => onChange(!pressed)}
      className="inline-flex min-h-11 items-center gap-2 rounded-xl border border-border bg-bg-primary px-3 text-sm font-semibold text-text-secondary hover:border-ink-blue aria-pressed:border-ink-blue aria-pressed:bg-tone-blue aria-pressed:text-ink-blue">
      <Icon size={16} aria-hidden="true" />{children}
      <span aria-hidden="true" className={`relative h-4 w-7 rounded-full ${pressed ? "bg-action" : "bg-text-secondary"}`}>
        <span className={`absolute top-0.5 size-3 rounded-full bg-white ${pressed ? "right-0.5" : "left-0.5"}`} />
      </span>
    </button>
  );
}
