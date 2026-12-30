import { useEffect, useMemo, useRef, useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { Download, ImageDown, X } from "lucide-react";
import { dailyPoster, POSTER_PAGE_SIZE } from "../../utils/dailyPoster";
import { getPosterStats } from "../../api/weeklyTraining";
import { drawDailyPoster } from "../../utils/drawDailyPoster";

export default function DailyPosterButton({ report, activeOnly }) {
  return (
    <Dialog.Root>
      <Dialog.Trigger asChild>
        <button type="button" className="button-ghost inline-flex min-h-11 items-center gap-2">
          <ImageDown size={17} aria-hidden="true" />导出周报长图
        </button>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-[80] bg-black/45" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-[81] flex max-h-[92dvh] w-[calc(100vw-24px)] max-w-2xl -translate-x-1/2 -translate-y-1/2 flex-col overflow-hidden rounded-2xl border border-border bg-bg-primary text-text-primary shadow-xl">
          <header className="flex items-center justify-between gap-2 px-4 py-2">
            <Dialog.Title className="m-0 text-lg font-bold">周训练报告 · 导出预览</Dialog.Title>
            <Dialog.Close className="grid size-11 shrink-0 place-items-center rounded-xl hover:bg-bg-secondary" aria-label="关闭预览">
              <X size={19} aria-hidden="true" />
            </Dialog.Close>
          </header>
          <Dialog.Description className="m-0 px-4 pb-3 text-sm text-text-secondary">
            {report.weekStart} — {report.weekEnd} · {activeOnly ? "仅现役队员" : "所选周名册"}
          </Dialog.Description>
          <PosterLoader key={report.weekStart + String(activeOnly)} source={report} activeOnly={activeOnly} />
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function PosterLoader({ source, activeOnly }) {
  const [stats, setStats] = useState(null);
  const [error, setError] = useState(false);
  const [retry, setRetry] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    getPosterStats(source.weekStart, activeOnly, controller.signal).then(result => {
      if (!controller.signal.aborted) setStats(result);
    }).catch(() => {
      if (!controller.signal.aborted) setError(true);
    });
    return () => controller.abort();
  }, [source.weekStart, activeOnly, retry]);

  if (error) return <div className="p-4" role="alert">周报小结读取失败。
    <button type="button" className="button-ghost" onClick={() => { setError(false); setRetry(retry + 1); }}>重试</button>
  </div>;
  if (!stats) return <p role="status" className="p-4">正在汇总成员训练数据…</p>;
  return <PosterEditor source={source} activeOnly={activeOnly} stats={stats} />;
}

function PosterEditor({ source, activeOnly, stats }) {
  const canvas = useRef(null);
  const [includeNames, setIncludeNames] = useState(false);
  const [page, setPage] = useState(0);
  const [image, setImage] = useState(null);
  const [error, setError] = useState("");
  const data = useMemo(() => dailyPoster(source, { activeOnly, showNames: includeNames, stats }),
    [source, activeOnly, includeNames, stats]);
  const pages = Math.ceil(data.rows.length / POSTER_PAGE_SIZE);
  const ready = image?.data === data && image.page === page;

  useEffect(() => {
    if (!pages) return;
    let active = true;
    let url;
    const node = canvas.current;
    const fail = () => setError("生成图片失败，请重新打开预览重试。");
    setImage(null);
    setError("");
    try {
      drawDailyPoster(node, data, page);
      node.parentElement.scrollTop = 0;
      node.toBlob(blob => {
        if (!active) return;
        if (!blob) return fail();
        url = URL.createObjectURL(blob);
        setImage({ url, data, page });
      }, "image/png");
    } catch {
      fail();
    }
    return () => {
      active = false;
      if (url) URL.revokeObjectURL(url);
    };
  }, [data, page, pages]);

  if (!pages) return <p role="status" className="p-4 text-sm">当前名册暂无成员，请切换周次或调整筛选。</p>;
  const filename = `WHUT-ACM_周训练_${source.weekStart}_周报${includeNames ? "_含姓名" : ""}${pages > 1 ? "_" + (page + 1) : ""}.png`;
  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 pb-3 text-sm">
        <span>七天打卡与个人小结 · 浅色长图</span>
        <label className="inline-flex min-h-11 cursor-pointer items-center gap-2">
          <input type="checkbox" checked={!includeNames} onChange={e => setIncludeNames(!e.target.checked)} />
          隐藏真实姓名
        </label>
      </div>
      <div className="min-h-0 overflow-y-auto border-y border-border bg-bg-secondary p-3" tabIndex={0} aria-label="播报图片预览">
        <canvas ref={canvas} role="img" className="block h-auto w-full rounded-xl"
          aria-label={`周训练小结与每日一题完成情况，${data.rows.length} 人，按时 ${data.onTime}，补交 ${data.makeup}，漏交 ${data.missing}，待完成 ${data.pending}`} />
      </div>
      <footer className="flex flex-wrap items-center justify-between gap-2 px-4 py-3 text-sm">
        {error ? <span role="alert" className="text-error">{error}</span> :
          <span role="status" className={includeNames ? "text-warning" : "text-text-secondary"}>
            {data.rows.length} 人 · {includeNames ? "含真实姓名，请核对" : "仅昵称"}
          </span>}
        {pages > 1 && <select aria-label="长图分页" className="min-h-11 rounded-xl border border-border bg-bg-primary"
          value={page} onChange={e => setPage(Number(e.target.value))}>
          {Array.from({ length: pages }, (_, i) => <option key={i} value={i}>第 {i + 1} / {pages} 张</option>)}
        </select>}
        <a className="button-primary inline-flex min-h-11 items-center gap-2 aria-disabled:pointer-events-none aria-disabled:opacity-50" aria-disabled={!ready}
          href={ready ? image.url : undefined} download={filename}>
          <Download size={16} aria-hidden="true" />{!ready && !error ? "生成中…" : pages > 1 ? "下载本张" : "下载 PNG"}
        </a>
      </footer>
    </>
  );
}
