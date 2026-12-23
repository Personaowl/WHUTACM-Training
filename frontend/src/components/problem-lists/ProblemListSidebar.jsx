import { Archive, BadgeCheck, Globe2, LockKeyhole, Search, Star } from "lucide-react";

export function VisibilityBadge({ list }) {
  if (list.reviewStatus === "PENDING") return <span className="shrink-0 rounded-lg bg-tone-amber px-2 py-1 text-xs font-bold text-warning">{list.problemCount ? "待审核" : "审核暂停"}</span>;
  if (list.reviewStatus === "REJECTED") return <span className="shrink-0 rounded-lg bg-tone-danger px-2 py-1 text-xs font-bold text-error">已退回</span>;
  const [Icon, label, tone] = list.archived ? [Archive, "历史投稿", "bg-bg-secondary text-text-secondary"]
    : list.official ? [BadgeCheck, "官方", "bg-tone-blue text-ink-blue"]
    : list.shared ? [Globe2, "公开", "list-mode-badge"]
    : [LockKeyhole, "私人", "bg-bg-secondary text-text-secondary"];
  return <span className={`inline-flex shrink-0 items-center gap-1 rounded-lg px-2 py-1 text-xs font-bold ${tone}`}>
    <Icon size={14} aria-hidden="true" />{label}
  </span>;
}

export default function ProblemListSidebar({ loading, sharedOnly, lists, results, query, setQuery, filter, setFilter, selectedId, onSelect }) {
  const filters = sharedOnly
    ? [["all", "全部"], ["official", "官方"], ["public", "成员"], ["favorite", "收藏"]]
    : [["all", "全部"], ["private", "私人"], ["review", "审核"], ["published", "已公开"]];
  const searchLabel = sharedOnly ? "搜索题单或作者" : "搜索我的题单";
  return (
    <aside className="rounded-2xl border border-border bg-bg-primary p-3">
      <label className="relative flex items-center">
        <Search size={17} className="pointer-events-none absolute left-3 text-text-secondary" aria-hidden="true" />
        <input type="search" aria-label={searchLabel} placeholder={searchLabel} value={query}
          onChange={event => setQuery(event.target.value)} className="form-input min-h-11 min-w-0" style={{ paddingLeft: 38 }} />
      </label>
      <div className="my-3 flex flex-wrap gap-1 rounded-xl bg-bg-secondary p-1" role="group" aria-label="筛选题单">
        {filters.map(([key, label]) =>
          <button type="button" key={key} aria-pressed={filter === key} onClick={() => setFilter(key)}
            className={`min-h-11 min-w-11 flex-1 whitespace-nowrap rounded-lg px-1 text-sm font-semibold ${filter === key
              ? "bg-bg-primary text-ink-blue shadow-xs" : "text-text-secondary hover:text-text-primary"}`}>
            {label}
          </button>)}
      </div>
      <p role="status" className="mb-2 px-2 text-xs text-text-secondary">
        {loading ? "正在加载题单…" : `显示 ${results.length} / ${lists.length} 份题单`}
      </p>
      {!loading && !results.length && <p className="p-3 text-sm text-text-secondary">
        {query ? "没有匹配的题单" : filter === "favorite" ? "还没有收藏题单" : "暂无题单"}
      </p>}
      <div className="grid max-h-[34vh] gap-2 overflow-y-auto p-1 lg:max-h-[65vh]">
        {results.map(item => (
          <button key={item.id} type="button" onClick={() => onSelect(item.id)}
            aria-pressed={selectedId === item.id}
            className="library-select min-w-0 rounded-xl border border-border bg-bg-primary p-3 text-left hover:bg-bg-secondary">
            <span className="flex items-start justify-between gap-2">
              <strong className="min-w-0 text-sm text-text-primary [overflow-wrap:anywhere]">{item.name}</strong>
              <VisibilityBadge list={item} />
            </span>
            <span className="mt-2 flex items-center gap-2 text-xs text-text-secondary">
              {item.favorite && <Star size={14} fill="currentColor" aria-label="已收藏" className="shrink-0 text-ink-blue" />}
              <span className="min-w-0 flex-1 [overflow-wrap:anywhere]">{item.archived ? "历届成员" : item.owner ? "我创建的" : item.ownerDisplayName || item.ownerUsername}</span>
              <span className="shrink-0 tabular-nums">已完成 {item.completedCount} / {item.problemCount}</span>
            </span>
          </button>
        ))}
      </div>
    </aside>
  );
}
