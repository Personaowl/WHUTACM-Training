import { useEffect, useState } from "react";
import { getPlatformOverviews } from "../api/platformOverview";
import { needsPlatformPolling } from "../utils/platformOverview.js";

import { pollSnapshot } from "../utils/pollSnapshot.js";
export default function usePlatformOverviews(userId, enabled = true) {
  const [state, setState] = useState({ userId: null, overviews: {}, loading: true, error: "" });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    if (!userId || !enabled) return undefined;
    setState({ userId, overviews: {}, loading: true, error: "" });
    return pollSnapshot(signal => getPlatformOverviews(userId, signal), rows => {
      setState({ userId, overviews: Object.fromEntries(rows.map(item => [item.platform, item])), loading: false, error: "" });
      return needsPlatformPolling(rows);
    }, error => setState(current => ({ ...current, loading: false, error: error.message || "统计暂时无法加载" })));
  }, [userId, enabled, revision]);
  const current = state.userId === userId && enabled ? state : { overviews: {}, loading: Boolean(userId), error: "" };
  return { ...current, reload: () => setRevision(value => value + 1) };
}
