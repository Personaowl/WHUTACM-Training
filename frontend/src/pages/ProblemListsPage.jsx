import { FolderPlus, BookOpenText, BookCopy, X } from "lucide-react";
import { useAuth } from "../context/AuthContext";
import useProblemLists from "../hooks/useProblemLists";
import PageHeading from "../components/ui/PageHeading";
import ProblemListSidebar from "../components/problem-lists/ProblemListSidebar";
import ProblemListDetails from "../components/problem-lists/ProblemListDetails";
import { ListEditorDialog, ProblemEditorDialog } from "../components/problem-lists/ProblemListDialogs";

export default function ProblemListsPage({ sharedOnly = false }) {
  const { isAdmin } = useAuth();
  const {
    lists, results, query, setQuery, filter, setFilter, updatePersonalState, selectedId, setSelectedId, detail, loading, detailLoading,
    saving, error, setError, openCreateList, openEditList, removeList,
    openAddProblem, openEditProblem, removeProblem, listEditor, problemEditor,
  } = useProblemLists(sharedOnly);

  return (
    <div className="library-page stack-y-5">
      <header className="flex flex-wrap items-end justify-between gap-4">
        <PageHeading icon={sharedOnly ? BookCopy : BookOpenText} title={sharedOnly ? "共享题单" : "我的题单"} tone={sharedOnly ? "mint" : "violet"} />
        <button type="button" className="button-primary inline-flex items-center gap-2" onClick={openCreateList}>
          <FolderPlus size={16} aria-hidden="true" />{sharedOnly && isAdmin ? "发布官方题单" : "创建题单"}
        </button>
      </header>

      {error && (
        <div className="flex items-start justify-between gap-3 rounded-xl border border-border bg-tone-danger px-4 py-3 text-sm text-error">
          <span>{error}</span>
          <button type="button" onClick={() => setError("")} aria-label="关闭错误提示" className="border-0 bg-transparent text-error"><X size={15} /></button>
        </div>
      )}

      <section className="library-workspace grid min-h-[560px] gap-4 lg:grid-cols-[320px_minmax(0,1fr)]">
        <ProblemListSidebar
          loading={loading} sharedOnly={sharedOnly} lists={lists} results={results}
          query={query} setQuery={setQuery} filter={filter} setFilter={setFilter}
          selectedId={selectedId} onSelect={setSelectedId}
        />

        <ProblemListDetails
          detailLoading={detailLoading} detail={detail} saving={saving} updatePersonalState={updatePersonalState}
          openEditList={openEditList} removeList={removeList} openAddProblem={openAddProblem}
          openEditProblem={openEditProblem} removeProblem={removeProblem}
        />
      </section>

      <ListEditorDialog {...listEditor} isAdmin={isAdmin} />
      <ProblemEditorDialog {...problemEditor} />
    </div>
  );
}
