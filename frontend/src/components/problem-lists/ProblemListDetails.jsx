import { ExternalLink, Check, Circle, Link2, Pencil, Plus, Star, Trash2 } from "lucide-react";
import { useState } from "react";
import { VisibilityBadge } from "./ProblemListSidebar";
import UserAvatar from "../ui/UserAvatar";
import { canAddProblem } from "../../utils/problemListPermissions.js";
import EmptyState from "../ui/EmptyState";
import AddToProblemListButton from "../ui/AddToProblemListButton";
import SurfaceContours from "../ui/SurfaceContours";

export default function ProblemListDetails({
  detailLoading, detail, saving, updatePersonalState, openEditList, removeList,
  openAddProblem, openEditProblem, removeProblem,
}) {
  const completed = new Set(detail?.completedItemIds);
  const total = detail?.problems.length ?? 0;
  const pending = detail?.list.reviewStatus === "PENDING";
  const rejected = detail?.list.reviewStatus === "REJECTED";
  return (
        <main className="overflow-hidden rounded-2xl border border-border bg-bg-primary shadow-[0_12px_36px_rgba(17,17,17,0.035)]">
          {detailLoading ? (
            <div className="p-6 animate-pulse">
              <div className="h-7 w-52 rounded-sm bg-bg-secondary" />
              <div className="mt-3 h-4 w-96 max-w-full rounded-sm bg-bg-secondary" />
              <div className="mt-8 stack-y-3">{Array.from({ length: 3 }).map((_, index) => <div key={index} className="h-28 rounded-xl bg-bg-secondary" />)}</div>
            </div>
          ) : detail ? (
            <>
              <div className="library-detail-heading surface-contour-host border-b border-border p-5 sm:p-6">
                <SurfaceContours tone="violet" />
                <div className="flex flex-wrap items-start justify-between gap-3">
                  <div className="min-w-0">
                    <div className="flex flex-wrap items-center gap-2">
                      <h2 className="m-0 text-xl font-bold text-text-primary [overflow-wrap:anywhere]">{detail.list.name}</h2>
                      <VisibilityBadge list={detail.list} />
                    </div>
                    <div className="mt-2 flex flex-wrap items-center gap-2 text-sm text-text-secondary">
                      {!detail.list.archived && <UserAvatar decorative size={28} user={{
                        avatarUrl: detail.ownerAvatarUrl, displayName: detail.list.ownerDisplayName, username: detail.list.ownerUsername,
                      }} />}
                      <span className="[overflow-wrap:anywhere]">{detail.list.archived ? "历史公共题单 · 已停止投稿" : detail.list.ownerDisplayName || detail.list.ownerUsername}</span>
                      <span>· {detail.list.problemCount} 道题</span>
                    </div>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    {detail.list.shared && <>
                      <button type="button" aria-pressed={detail.list.favorite} disabled={saving}
                        onClick={() => updatePersonalState()}
                        className="inline-flex min-h-11 items-center gap-1.5 rounded-xl border border-border bg-bg-primary px-3 text-sm font-semibold aria-pressed:text-ink-blue">
                        <Star size={16} aria-hidden="true" fill={detail.list.favorite ? "currentColor" : "none"} />
                        {detail.list.favorite ? "已收藏" : "收藏"}
                      </button>
                      <ShareLink key={detail.list.id} id={detail.list.id} />
                    </>}
                    {detail.list.owner && <>
                      {!detail.list.shared && (total > 0 || pending) && (
                        <button type="button" onClick={() => openEditList(!pending)} disabled={saving}
                          className="button-primary min-h-11">
                          {pending ? "撤回申请" : rejected ? "重新提交" : "申请公开"}
                        </button>
                      )}
                      <button type="button" onClick={() => openEditList()} disabled={saving} className="library-icon-button" aria-label="编辑题单" title="编辑题单">
                        <Pencil size={17} aria-hidden="true" />
                      </button>
                      <button type="button" onClick={removeList} disabled={saving} className="library-icon-button is-danger" aria-label="删除题单" title="删除题单">
                        <Trash2 size={17} aria-hidden="true" />
                      </button>
                    </>}
                  </div>
                </div>
                {detail.list.description && <p className="mt-3 whitespace-pre-line text-sm leading-6 text-text-secondary [overflow-wrap:anywhere]">{detail.list.description}</p>}
                {detail.list.owner && !detail.list.official && (
                  <p className="mt-3 rounded-xl border border-border bg-bg-primary p-3 text-sm text-text-secondary [overflow-wrap:anywhere]">
                    {rejected ? `退回原因：${detail.list.reviewNote}` :
                      pending && !total ? "审核已暂停。添加题目后会自动恢复审核，也可以撤回申请。" :
                      pending ? "已提交审核。审核通过前不会公开，修改后将以最新内容为准。" :
                      detail.list.shared ? "修改题单或增删、编辑题目后会暂时下架，重新审核通过后恢复公开。" :
                      !total ? "添加题目后即可申请公开。" : "目前仅自己可见。"}
                  </p>
                )}
                {total > 0 && <div className="mt-5">
                  <div className="mb-2 flex flex-wrap items-center justify-between gap-1 text-sm">
                    <strong>我的进度</strong>
                    <span className="font-semibold tabular-nums text-ink-blue">{completed.size} / {total} · {Math.round(completed.size / total * 100)}%</span>
                  </div>
                  <progress aria-label="我的题单进度" value={completed.size} max={total} className="library-progress" />
                  <p className="mt-2 text-xs text-text-secondary">手动标记，仅自己可见，不计积分或考勤。</p>
                </div>}
              </div>

              <div className="p-5 sm:p-6">
                <div className="mb-4 flex items-center justify-between gap-3">
                  <h3 className="m-0 text-base font-bold text-text-primary">题目</h3>
                  {canAddProblem(detail.list) && (
                    <button type="button" onClick={openAddProblem} className="button-primary inline-flex items-center gap-2">
                      <Plus size={15} />添加题目
                    </button>
                  )}
                </div>

                {detail.problems.length === 0 ? (
                  <EmptyState title="题单还是空的" />
                ) : (
                  <div className="stack-y-3">
                    {detail.problems.map((problem, index) => (
                      <ProblemRow
                        key={problem.id}
                        problem={problem}
                        index={index + 1}
                        editable={canAddProblem(detail.list)}
                        completed={completed.has(problem.id)}
                        saving={saving}
                        onComplete={() => updatePersonalState(problem.id)}
                        onEdit={() => openEditProblem(problem)}
                        onDelete={() => removeProblem(problem)}
                      />
                    ))}
                  </div>
                )}
              </div>
            </>
          ) : (
            <div className="flex min-h-[520px] items-center justify-center p-6">
              <EmptyState title="暂无可展示的题单" />
            </div>
          )}
        </main>
  );
}

function ShareLink({ id }) {
  const [label, setLabel] = useState("复制链接");
  async function copy() {
    const url = new URL("/shared-problem-lists", window.location.origin);
    url.searchParams.set("list", id);
    try {
      await navigator.clipboard.writeText(url.href);
      setLabel("已复制");
    } catch {
      window.prompt("复制题单链接", url.href);
    }
  }
  return <button type="button" onClick={copy} onBlur={() => setLabel("复制链接")}
    className="inline-flex min-h-11 items-center gap-1.5 rounded-xl border border-border bg-bg-primary px-3 text-sm font-semibold">
    <Link2 size={16} aria-hidden="true" /><span role="status">{label}</span>
  </button>;
}

function ProblemRow({ problem, index, editable, completed, saving, onComplete, onEdit, onDelete }) {
  const tags = String(problem.tags || "").split(",").map((tag) => tag.trim()).filter(Boolean);
  return (
    <article className="library-problem-row">
        <button type="button" disabled={saving} aria-pressed={completed} onClick={onComplete}
          aria-label={`${completed ? "撤销完成" : "标记完成"}：${problem.title}`} className="library-complete">
          {completed ? <Check size={19} aria-hidden="true" /> : <Circle size={17} aria-hidden="true" />}
          {completed ? "已完成" : "未完成"}
        </button>
        <div className="library-problem-content">
          <a href={problem.link} target="_blank" rel="noreferrer" className="library-problem-title">
            <span>{String(index).padStart(2, "0")}. {problem.title}</span><ExternalLink size={16} aria-hidden="true" />
          </a>
          <div className="mt-1 flex flex-wrap items-center gap-2 text-xs text-text-secondary">
            {problem.problemKey && <span className="font-mono font-bold">{problem.problemKey}</span>}
            {problem.rating != null && <span>Rating {problem.rating}</span>}
          </div>
          {tags.length > 0 && <div className="mt-2 flex flex-wrap gap-1.5">{tags.map((tag) => <span key={tag} className="rounded-md bg-bg-primary px-2 py-1 text-xs text-text-secondary ring-1 ring-border">{tag}</span>)}</div>}
          {problem.note && <p className="m-0 mt-3 border-l-2 border-border pl-3 text-xs leading-5 text-text-secondary">{problem.note}</p>}
        </div>
        <div className="library-problem-actions" role="group" aria-label={`${problem.title}的操作`}>
          <AddToProblemListButton problem={problem} compact initialNote={problem.note || ""} />
          {editable && <>
            <button type="button" disabled={saving} onClick={onEdit} className="library-icon-button" aria-label="编辑题目" title="编辑题目"><Pencil size={18} aria-hidden="true" /></button>
            <button type="button" disabled={saving} onClick={onDelete} className="library-icon-button is-danger" aria-label="移除题目" title="移除题目"><Trash2 size={18} aria-hidden="true" /></button>
          </>}
        </div>
    </article>
  );
}
