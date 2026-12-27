import { useEffect, useMemo, useRef, useState } from "react";
import * as Dialog from "@radix-ui/react-dialog";
import { Download, ImageDown, X } from "lucide-react";
import { dailyPoster, POSTER_PAGE_SIZE } from "../../utils/dailyPoster";
import { drawDailyPoster } from "../../utils/drawDailyPoster";

export default function DailyPosterButton({ report, activeOnly, hideRealNames }) {
  return (
    <Dialog.Root>
      <Dialog.Trigger asChild>
        <button type="button" className="button-ghost inline-flex min-h-11 items-center gap-2">
          <ImageDown size={17} aria-hidden="true" />导出周报长图
        </button>
      </Dialog.Trigger>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-[80] bg-black/45" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-[81] flex max-h-[92dvh] w-[calc(100vw-24px)] max-w-xl -translate-x-1/2 -translate-y-1/2 flex-col overflow-hidden rounded-2xl border border-border bg-bg-primary text-text-primary shadow-xl">
          <header className="flex items-center justify-between gap-2 px-4 py-2">
            <Dialog.Title className="m-0 text-lg font-bold">每日一题 · 周报预览</Dialog.Title>
            <Dialog.Close className="grid size-11 shrink-0 place-items-center rounded-xl hover:bg-bg-secondary" aria-label="关闭预览">
              <X size={19} aria-hidden="true" />
            </Dialog.Close>
          </header>
          <Dialog.Description className="m-0 px-4 pb-3 text-sm text-text-secondary">
            {report.weekStart} — {report.weekEnd} · {activeOnly ? "仅现役队员" : "所选周名册"}
          </Dialog.Description>
          <PosterEditor source={report} activeOnly={activeOnly} allowNames={!hideRealNames} />
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

function PosterEditor({ source, activeOnly, allowNames }) {
  const canvas = useRef(null);
  const [showNames, setShowNames] = useState(false);
  const [page, setPage] = useState(0);
  const [image, setImage] = useState(null);
  const [error, setError] = useState("");
  const includeNames = allowNames && showNames;
  const data = useMemo(() => dailyPoster(source, { activeOnly, showNames: includeNames }),
    [source, activeOnly, includeNames]);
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
  const filename = `WHUT-ACM_每日一题_${source.weekStart}_周报${includeNames ? "_含姓名" : ""}${pages > 1 ? "_" + (page + 1) : ""}.png`;
  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-2 px-4 pb-3 text-sm">
        <span>周一至周日 · 每日完成一题即打卡</span>
        {allowNames ? <label className="inline-flex min-h-11 items-center gap-2">
          <input type="checkbox" checked={showNames} onChange={e => setShowNames(e.target.checked)} />
          显示真实姓名
        </label> : <span>已隐藏真实姓名</span>}
      </div>
      <div className="min-h-0 overflow-y-auto border-y border-border bg-bg-secondary p-3" tabIndex={0} aria-label="播报图片预览">
        <canvas ref={canvas} role="img" className="block h-auto w-full rounded-xl"
          aria-label={`每日一题完成情况，${data.rows.length} 人，按时 ${data.onTime}，补交 ${data.makeup}，漏交 ${data.missing}，待完成 ${data.pending}`} />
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
