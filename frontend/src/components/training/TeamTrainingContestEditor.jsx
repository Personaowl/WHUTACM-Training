import { useEffect, useRef, useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { saveTeamTrainingContest } from "../../api/contests";
import { PRIMARY, SECONDARY } from "./teamTrainingLinks";

const INPUT = "w-full min-w-0 min-h-11 rounded-ui border border-border bg-bg-primary px-3 py-2 text-sm";
export default function ContestEditor({ contest, onClose, onSaved, trigger }) {
  const [draft, setDraft] = useState(() => ({
    title: contest.title ?? "",
    invitationUrl: contest.invitationUrl ?? "",
    contestUrl: contest.contestUrl ?? "",
  }));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const errorRef = useRef(null);
  useEffect(() => { if (error) errorRef.current?.focus(); }, [error, saving]);

  function update(event) {
    const { name, value } = event.target;
    setDraft(previous => ({ ...previous, [name]: value }));
  }

  async function submit(event) {
    event.preventDefault();
    if (saving) return;
    setSaving(true);
    setError("");
    try {
      const response = await saveTeamTrainingContest(contest.id, {
        title: draft.title.trim(), contestUrl: draft.contestUrl.trim(), invitationUrl: draft.invitationUrl.trim(),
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
          className="fixed left-1/2 top-1/2 z-50 max-h-[90dvh] w-[min(92vw,540px)] -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-ui border border-border bg-bg-primary p-5 shadow-lg sm:p-6"
          onCloseAutoFocus={event => { event.preventDefault(); trigger.current?.focus(); }}
          onEscapeKeyDown={event => { if (saving) event.preventDefault(); }}
          onInteractOutside={event => event.preventDefault()}
        >
          <Dialog.Title className="m-0 text-lg font-bold">{contest.id == null ? "创建训练赛" : "编辑训练赛"}</Dialog.Title>
          <Dialog.Description className="mt-1 text-sm text-text-secondary">
            填写已在 Codeforces 创建的比赛。发布后，所有登录成员都可查看。
          </Dialog.Description>
          <form onSubmit={submit} className="mt-4 grid gap-3">
            {error && <p ref={errorRef} tabIndex={-1} role="alert" className="m-0 text-sm text-error">{error}</p>}
            <fieldset disabled={saving} className="m-0 grid min-w-0 gap-3 border-0 p-0">
              <label className="grid gap-1 text-sm font-medium">比赛名称
                <input name="title" className={INPUT} value={draft.title} onChange={update} required maxLength={120} />
              </label>
              <label className="grid gap-1 text-sm font-medium">邀请链接
                <input name="invitationUrl" type="url" className={INPUT} value={draft.invitationUrl} onChange={update}
                  required maxLength={320} autoComplete="off" spellCheck={false} />
              </label>
              <label className="grid gap-1 text-sm font-medium">比赛链接
                <input name="contestUrl" type="url" className={INPUT} value={draft.contestUrl} onChange={update}
                  required maxLength={320} autoComplete="off" spellCheck={false} />
              </label>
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
