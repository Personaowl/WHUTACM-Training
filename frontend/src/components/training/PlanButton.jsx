import { useState } from "react";
import { Check, Plus } from "lucide-react";
import { saveUpsolvePlan } from "../../api/upsolve";
import { requireUpsolveData } from "../../utils/upsolve";
import "./ContestReview.css";

export default function PlanButton({ note, task, state, onAdded }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function add() {
    setBusy(true);
    setError("");
    try {
      const response = await saveUpsolvePlan(null, {
        link: task.link, title: (task.index + ". " + task.title).slice(0, 255),
        note: note.slice(0, 1000),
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
    <button type="button" className="review-add" aria-label={"加入补题：" + task.index} disabled={busy} onClick={add}>
      <Plus size={14} />{busy ? "添加中…" : "加入补题"}
    </button>
    {error && <small role="alert" className="block text-error">{error}</small>}
  </div>;
}
