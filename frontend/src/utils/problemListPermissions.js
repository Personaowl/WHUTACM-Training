export function visibleProblemLists(lists, sharedOnly = false) {
  return (lists || []).filter(list => sharedOnly ? list.shared : list.owner && !list.archived);
}

export function filterProblemLists(lists, query, filter) {
  const term = query.trim().toLowerCase();
  return lists.filter(list => {
    if (filter === "favorite" && !list.favorite) return false;
    if (filter === "official" && !list.official) return false;
    if (filter === "public" && (!list.shared || list.official || list.archived)) return false;
    const inReview = list.reviewStatus === "REJECTED" || list.reviewStatus === "PENDING";
    if (filter === "review" && !inReview) return false;
    if (filter === "private" && (list.shared || inReview)) return false;
    if (filter === "published" && !list.shared) return false;
    return !term || [list.name, list.ownerDisplayName, list.ownerUsername]
      .some(value => value?.toLowerCase().includes(term));
  });
}

export function canAddProblem(list) {
  return Boolean(list?.owner && !list.archived);
}
