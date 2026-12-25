import { useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { updateSchoolProfile } from "../../api/admin";

const fields = [
  ["realName", "姓名", 100],
  ["college", "学院", 150],
  ["className", "班级", 150],
];

export default function SchoolProfileDialog({ target, trigger, onClose, onSaved }) {
  const [draft, setDraft] = useState(() => Object.fromEntries(fields.map(([key]) => [key, target[key] ?? ""])));
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const changes = Object.fromEntries(fields
    .filter(([key]) => draft[key].trim() !== (target[key] ?? ""))
    .map(([key]) => [key, draft[key].trim()]));
  const changed = Object.keys(changes).length > 0;

  async function save(event) {
    event.preventDefault();
    if (saving || !changed) return;
    setSaving(true);
    setError("");
    try {
      const response = await updateSchoolProfile(target.id, changes);
      if (response.code !== 200) {
        setError(response.message || "保存失败，请检查填写内容后重试");
        return;
      }
      const { realName, college, className } = response.data;
      onSaved({ realName, college, className });
    } catch {
      setError("保存失败，请检查网络后重试");
    } finally {
      setSaving(false);
    }
  }

  return (
    <Dialog.Root open onOpenChange={open => { if (!open && !saving) onClose(); }}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-[80] bg-black/40" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-[81] max-h-[90dvh] w-[min(92vw,460px)] -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-2xl border border-border bg-bg-primary p-5 text-text-primary shadow-lg sm:p-6"
          onPointerDownOutside={event => { if (changed) event.preventDefault(); }}
          onCloseAutoFocus={event => {
            event.preventDefault();
            const previous = trigger.isConnected ? trigger : document.querySelector(".directory-search input");
            previous?.focus({ preventScroll: true });
          }}>
          <Dialog.Title className="m-0 text-lg font-bold">编辑校内资料</Dialog.Title>
          <Dialog.Description className="mb-4 mt-1 text-sm text-text-secondary [overflow-wrap:anywhere]">
            {target.displayName || target.username} · @{target.username}
          </Dialog.Description>
          <form onSubmit={save} autoComplete="off">
            <fieldset disabled={saving} className="m-0 grid min-w-0 gap-3 border-0 p-0">
              {fields.map(([key, label, limit]) => (
                <label key={key} className="grid min-w-0 gap-1.5 text-sm font-semibold">
                  {label}
                  <input className="form-input min-h-11 min-w-0 font-normal" name={key} maxLength={limit}
                    value={draft[key]} onChange={event => setDraft({ ...draft, [key]: event.target.value })} />
                </label>
              ))}
            </fieldset>
            <p className="mt-3 text-sm text-text-secondary">仅保存修改过的项目，留空会清除原有内容。</p>
            {error && <p role="alert" className="text-sm text-error">{error}</p>}
            <div className="mt-5 flex justify-end gap-2">
              <Dialog.Close disabled={saving} type="button" className="button-ghost min-h-11">取消</Dialog.Close>
              <button type="submit" className="button-primary min-h-11 disabled:opacity-50" disabled={saving || !changed}>
                {saving ? "保存中…" : "保存修改"}
              </button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
