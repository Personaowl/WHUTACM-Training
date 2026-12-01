import { useEffect, useRef, useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { ExternalLink, Flag, Plus } from "lucide-react";
import { deleteTeamTrainingContest, getTeamTrainingContests, saveTeamTrainingContest } from "../../api/contests";
import { useAuth } from "../../context/AuthContext";
import Pagination from "../ui/Pagination";
import { ListSkeleton } from "../ui/Skeleton";
import TeamTrainingResources from "./TeamTrainingResources";

const PRIMARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui bg-text-primary px-4 py-2 text-sm font-semibold text-white hover:opacity-90 disabled:opacity-50";
const SECONDARY = "inline-flex min-h-11 items-center justify-center gap-2 rounded-ui border border-border bg-white px-4 py-2 text-sm font-semibold text-text-primary hover:bg-bg-secondary disabled:opacity-50";
const INPUT = "w-full min-w-0 min-h-11 rounded-ui border border-border bg-white px-3 py-2 text-sm";
const SHANGHAI_TIME = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short" });
const SHANGHAI_FIELDS = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Shanghai", year: "numeric", month: "2-digit", day: "2-digit",
  hour: "2-digit", minute: "2-digit", hourCycle: "h23",
});

function initialDraft(contest) {
  let startsAt = "";
  if (contest.startsAtSeconds != null) {
    const fields = Object.fromEntries(SHANGHAI_FIELDS.formatToParts(contest.startsAtSeconds * 1000)
      .map(({ type, value }) => [type, value]));
    startsAt = fields.year + "-" + fields.month + "-" + fields.day + "T" + fields.hour + ":" + fields.minute;
  }
  return {
    title: contest.title ?? "", contestUrl: contest.contestUrl ?? "", invitationUrl: contest.invitationUrl ?? "",
    startsAt, note: contest.note ?? "", teamOnly: contest.teamOnly ?? true,
  };
}

function ContestEditor({ contest, onClose, onSaved, trigger }) {
  const [draft, setDraft] = useState(() => initialDraft(contest));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const errorRef = useRef(null);
  useEffect(() => { if (error) errorRef.current?.focus(); }, [error, saving]);

  function update(event) {
    const { name, type, value, checked } = event.target;
    setDraft(previous => ({ ...previous, [name]: type === "checkbox" ? checked : value }));
  }

  async function submit(event) {
    event.preventDefault();
    if (saving) return;
    setSaving(true);
    setError("");
    try {
      const response = await saveTeamTrainingContest(contest.id, {
        ...draft, title: draft.title.trim(), contestUrl: draft.contestUrl.trim(), invitationUrl: draft.invitationUrl.trim(),
      });
      if (response?.code !== 200) {
        setError(response?.message || "保存失败，请重试");
        return;
      }
      onSaved(contest.id == null);
    } catch {
      setError("暂时无法保存，请稍后重试");
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog.Root open onOpenChange={open => { if (!open && !saving) onClose(); }}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/40" />
        <Dialog.Content
          className="fixed left-1/2 top-1/2 z-50 max-h-[90dvh] w-[min(92vw,540px)] -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-ui border border-border bg-white p-5 shadow-lg sm:p-6"
          onCloseAutoFocus={event => { event.preventDefault(); trigger.current?.focus(); }}
          onEscapeKeyDown={event => { if (saving) event.preventDefault(); }}
          onInteractOutside={event => event.preventDefault()}
        >
          <Dialog.Title className="m-0 text-lg font-bold">{contest.id == null ? "创建训练赛" : "编辑训练赛"}</Dialog.Title>
          <Dialog.Description className="mt-1 text-sm text-text-secondary">
            请先在 Codeforces 创建比赛。这里仅发布入口，不会代为建赛或报名。
          </Dialog.Description>
          <form onSubmit={submit} className="mt-4 grid gap-3">
            {error && <p ref={errorRef} tabIndex={-1} role="alert" className="m-0 text-sm text-error">{error}</p>}
            <fieldset disabled={saving} className="m-0 grid min-w-0 gap-3 border-0 p-0">
              <label className="grid gap-1 text-sm font-medium">比赛名称
                <input name="title" className={INPUT} value={draft.title} onChange={update} required maxLength={120} />
              </label>
              <label className="grid gap-1 text-sm font-medium">邀请链接
                <input name="invitationUrl" type="url" className={INPUT} value={draft.invitationUrl} onChange={update}
                  required maxLength={320} autoComplete="off" spellCheck={false} placeholder="https://codeforces.com/contestInvitation/…" />
              </label>
              <label className="grid gap-1 text-sm font-medium">比赛链接
                <input name="contestUrl" type="url" className={INPUT} value={draft.contestUrl} onChange={update}
                  required maxLength={320} spellCheck={false} placeholder="https://codeforces.com/contests/…" />
              </label>
              <label className="grid gap-1 text-sm font-medium">开赛时间（北京时间，可选）
                <input name="startsAt" type="datetime-local" className={INPUT} value={draft.startsAt} onChange={update} />
              </label>
              <label className="grid gap-1 text-sm font-medium">备注（可选）
                <textarea name="note" className={INPUT} rows={2} value={draft.note} onChange={update} maxLength={500} />
              </label>
              <label className="flex min-h-11 items-center gap-2 text-sm">
                <input name="teamOnly" type="checkbox" checked={draft.teamOnly} onChange={update} className="size-4 shrink-0" />
                仅现役队员与管理员可见
              </label>
              {!draft.teamOnly && <p className="m-0 text-sm text-text-secondary">所有登录用户都能看到邀请、成绩和题解，包括新注册用户。</p>}
            </fieldset>
            <div className="flex flex-wrap justify-end gap-2">
              <button type="button" className={SECONDARY} onClick={onClose} disabled={saving}>取消</button>
              <button type="submit" className={PRIMARY} disabled={saving}>{saving ? "保存中…" : "保存训练赛"}</button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

export default function TeamTrainingContests() {
  const { isAdmin, user } = useAuth();
  const [query, setQuery] = useState({ page: 1 });
  const [result, setResult] = useState(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [editor, setEditor] = useState(null);
  const [deleting, setDeleting] = useState(false);
  const trigger = useRef(null);
  const createButton = useRef(null);
  const view = result?.userId === user?.id ? result?.data : null;

  useEffect(() => {
    const controller = new AbortController();
    setError("");
    setResult(null);
    getTeamTrainingContests(query.page, controller.signal).then(response => {
      if (controller.signal.aborted) return;
      if (response?.code === 200 && response.data) setResult({ userId: user?.id, data: response.data });
      else setError(response?.message || "无法加载队内训练赛");
    }).catch(() => {
      if (!controller.signal.aborted) setError("无法加载队内训练赛");
    });
    return () => controller.abort();
  }, [query, user?.id]);

  function openEditor(event, contest) {
    trigger.current = event.currentTarget;
    setEditor(contest);
  }

  async function remove(contest) {
    if (!window.confirm("确定移除这场训练赛及其本站成绩、题解？不会更改 Codeforces 上的比赛。")) return;
    setDeleting(true);
    setNotice("");
    try {
      const response = await deleteTeamTrainingContest(contest.id);
      setNotice(response?.code === 200 ? "训练赛已移除" : response?.message || "移除失败");
      if (response?.code === 200) setQuery({ page: view.page });
    } catch {
      setNotice("暂时无法移除，请稍后重试");
    } finally {
      setDeleting(false);
    }
  }

  return (
    <section aria-labelledby="team-training-heading" className="rounded-ui border border-border bg-white p-4 sm:p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id="team-training-heading" className="m-0 inline-flex items-center gap-2 text-lg font-bold">
          <Flag size={19} aria-hidden="true" /> 队内训练赛
        </h2>
        {isAdmin && <button ref={createButton} type="button" className={PRIMARY} onClick={event => openEditor(event, {})}>
          <Plus size={16} aria-hidden="true" /> 创建训练赛
        </button>}
      </div>
      {notice && <p role="status" className="mt-2 text-sm text-text-secondary">{notice}</p>}
      <div className="mt-3">
        {error ? <div className="flex flex-wrap items-center gap-3">
          <p role="alert" className="m-0 text-sm text-error">{error}</p>
          <button type="button" className={SECONDARY} onClick={() => setQuery({ ...query })}>重试</button>
        </div> : !view ? <ListSkeleton rows={1} /> : view.items.length === 0
          ? <p className="m-0 text-sm text-text-secondary">暂时没有可查看的队内训练赛。</p>
          : <div className="grid gap-3">
            {view.items.map(contest => (
              <article key={contest.id} className="grid min-w-0 gap-3 rounded-ui border border-border bg-bg-secondary p-3 sm:p-4">
                <div className="min-w-0">
                  <h3 className="m-0 break-words text-base font-bold">{contest.title}</h3>
                  <p className="mt-1 mb-0 text-sm text-text-secondary">
                    Codeforces #{contest.contestId}
                    {contest.startsAtSeconds != null && <> · <time dateTime={new Date(contest.startsAtSeconds * 1000).toISOString()}>
                      {SHANGHAI_TIME.format(contest.startsAtSeconds * 1000)}
                    </time></>}
                    {isAdmin && (contest.teamOnly ? " · 现役和管理员可见" : " · 所有登录用户可见")}
                  </p>
                  {contest.note && <p className="mt-2 mb-0 whitespace-pre-wrap break-words text-sm">{contest.note}</p>}
                </div>
                <div className="flex flex-wrap gap-2">
                  <a className={PRIMARY} href={contest.invitationUrl} target="_blank" rel="noopener noreferrer">
                    接受邀请 <ExternalLink size={14} aria-hidden="true" />
                  </a>
                  <a className={SECONDARY} href={contest.contestUrl} target="_blank" rel="noopener noreferrer">
                    打开比赛 <ExternalLink size={14} aria-hidden="true" />
                  </a>
                  {isAdmin && <>
                    <button type="button" className={SECONDARY} onClick={event => openEditor(event, contest)}>编辑</button>
                    <button type="button" className={SECONDARY} disabled={deleting} onClick={() => remove(contest)}>移除</button>
                  </>}
                </div>
                <TeamTrainingResources contestId={contest.id} isAdmin={isAdmin} />
              </article>
            ))}
          </div>}
      </div>
      {view && <Pagination page={view.page} totalPages={view.totalPages} onPageChange={page => setQuery({ page })} />}
      {isAdmin && editor && <ContestEditor contest={editor} trigger={trigger} onClose={() => setEditor(null)} onSaved={created => {
        trigger.current = createButton.current;
        setEditor(null);
        setNotice(created ? "训练赛已发布" : "训练赛已更新");
        setQuery({ page: created ? 1 : view?.page ?? 1 });
      }} />}
    </section>
  );
}
