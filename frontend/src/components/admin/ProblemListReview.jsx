import { useEffect, useRef, useState } from "react";
import { Check, ClipboardCheck, ExternalLink, RefreshCw, Undo2 } from "lucide-react";
import { previewProblemList, reviewProblemList } from "../../api/admin";
import { CardSkeleton } from "../ui/Skeleton";

const author = list => list.ownerDisplayName || list.ownerUsername;
const panel = "min-w-0 rounded-2xl border border-border bg-bg-primary p-4 sm:p-5 [overflow-wrap:anywhere]";

export default function ProblemListReview({ queue, error, refresh }) {
  const [selected, setSelected] = useState(null);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  const current = queue?.find(item => item.id === selected) || queue?.[0];

  return (
    <section className="library-workspace grid items-start gap-4 lg:grid-cols-[280px_minmax(0,1fr)]">
      <div className={panel}>
        <header className="flex items-center justify-between gap-2">
          <h2 className="m-0 text-base font-bold">待审核{queue && ` · ${queue.length}`}</h2>
          <button type="button" className="button-ghost inline-flex items-center gap-1.5" disabled={busy}
            onClick={() => { setMessage(""); refresh(); }}>
            <RefreshCw size={15} aria-hidden="true" />刷新
          </button>
        </header>
        {message && <p role="status" className="mt-3 rounded-xl bg-bg-secondary p-3 text-sm">{message}</p>}
        {error && <p role="alert" className="mt-3 text-sm text-error">{error}</p>}
        {!!queue?.length && (
          <div className="mt-3 grid max-h-48 gap-2 overflow-y-auto lg:max-h-[65vh]">
            {queue.map(item => (
              <button key={item.id} type="button" disabled={busy} aria-pressed={current.id === item.id}
                className="library-select grid min-w-0 gap-1 rounded-xl border border-border bg-bg-primary p-3 text-left hover:bg-bg-secondary"
                onClick={() => { setMessage(""); setSelected(item.id); }}>
                <strong className="text-sm font-bold">{item.name}</strong>
                <span className="text-xs text-text-secondary">{author(item)} · {item.problemCount} 题</span>
              </button>
            ))}
          </div>
        )}
      </div>
      {current ? (
        <ReviewDetail key={current.id} id={current.id} busy={busy} setBusy={setBusy}
          onDone={result => { setMessage(result); refresh(); }} />
      ) : !queue && !error ? <CardSkeleton /> : (
        <div className={panel + " flex min-h-52 flex-col items-center justify-center gap-3 text-text-secondary"}>
          <ClipboardCheck size={32} aria-hidden="true" />
          {error ? "请刷新重试" : "暂无待审核题单"}
        </div>
      )}
    </section>
  );
}

function ReviewDetail({ id, busy, setBusy, onDone }) {
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState("");
  const [note, setNote] = useState("");
  const [invalid, setInvalid] = useState(false);
  const reason = useRef(null);

  useEffect(() => {
    let active = true;
    previewProblemList(id).then(resp => {
      if (resp.code !== 200) throw new Error(resp.message || "读取题单失败");
      if (active) setDetail(resp.data);
    }).catch(err => { if (active) setError(err.message || "读取题单失败"); });
    return () => { active = false; };
  }, [id]);

  if (!detail) return error ? <div role="alert" className={panel}>{error}，请刷新待审列表。</div> : <CardSkeleton />;
  const { list, problems } = detail;

  async function decide(approve) {
    if (busy) return;
    if (!approve && !note.trim()) {
      setInvalid(true);
      reason.current.focus();
      return;
    }
    if (approve && note.trim() && !window.confirm("已填写退回原因。仍要忽略原因并公开这份题单吗？")) return;
    setBusy(true);
    setError("");
    try {
      const resp = await reviewProblemList(id, { approve, version: list.reviewVersion, note: approve ? null : note.trim() });
      if (resp.code !== 200) throw new Error(resp.message || "审核失败");
      onDone(`已${approve ? "公开" : "退回"}「${list.name}」`);
    } catch (err) {
      setError(err.response?.data?.message || err.message || "审核失败，请刷新后重试");
    } finally {
      setBusy(false);
    }
  }

  return (
    <article className={panel}>
      <h2 className="m-0 text-xl font-bold">{list.name}</h2>
      <p className="mt-1 text-sm text-text-secondary">
        {author(list)} · {problems.length} 题{list.updatedAt && " · 更新于 " + list.updatedAt.replace("T", " ").slice(0, 16)}
      </p>
      {list.description && <p className="mt-3 whitespace-pre-wrap text-sm">{list.description}</p>}
      <ol className="my-4 max-h-[50vh] list-none divide-y divide-border overflow-y-auto rounded-xl border border-border p-0">
        {problems.map((item, index) => (
          <li key={item.id} className="grid gap-1 p-3 text-sm">
            <a href={item.link} target="_blank" rel="noopener noreferrer" className="font-bold text-ink-blue hover:underline">
              {index + 1}. {item.title} <ExternalLink className="inline" size={14} aria-hidden="true" />
              <span className="mt-1 block text-xs font-normal text-text-secondary">{item.link}</span>
            </a>
            {(item.rating || item.tags) && <span className="text-xs text-text-secondary">
              {[item.rating, item.tags].filter(Boolean).join(" · ")}
            </span>}
            {item.note && <p className="m-0 whitespace-pre-wrap">备注：{item.note}</p>}
          </li>
        ))}
      </ol>
      {list.owner ? <p>不能审核自己的题单，请由其他管理员处理。</p> : (
        <>
          <label htmlFor="review-note" className="text-sm font-bold">退回原因</label>
          <span className="ml-2 text-xs text-text-secondary">仅退回时必填，作者可见</span>
          <textarea id="review-note" ref={reason} rows={2} maxLength={500} disabled={busy} value={note}
            className="form-input mt-2 resize-y" placeholder="请说明需要修改的题目或内容"
            aria-invalid={invalid} aria-describedby={invalid ? "reason-error" : undefined}
            onChange={e => { setNote(e.target.value); setInvalid(false); }} />
          {invalid && <p id="reason-error" role="alert" className="mt-1 text-sm text-error">请先填写退回原因</p>}
          {error && <p role="alert" className="mt-2 text-sm text-error">{error}</p>}
          <div className="mt-3 flex flex-wrap justify-end gap-2">
            <button type="button" disabled={busy} onClick={() => decide(false)}
              className="button-ghost inline-flex min-h-11 items-center gap-2">
              <Undo2 size={16} aria-hidden="true" />退回修改
            </button>
            <button type="button" disabled={busy} onClick={() => decide(true)}
              className="button-primary inline-flex min-h-11 items-center gap-2">
              <Check size={16} aria-hidden="true" />通过并公开
            </button>
          </div>
        </>
      )}
    </article>
  );
}
