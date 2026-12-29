import { useEffect, useState } from "react";
import { getPlatformDetails } from "../api/platformOverview.js";
import { pollSnapshot } from "../utils/pollSnapshot.js";

export default function usePlatformDetails(userId, platform = null, enabled = true) {
  const key = `${userId}:${platform || "all"}`;
  const [state, setState] = useState({ key: null, data: null, loading: true, error: "" });
  const [revision, setRevision] = useState(0);
  useEffect(() => {
    if (!userId || !enabled) return;
    setState({ key, data: null, loading: true, error: "" });
    return pollSnapshot(signal => getPlatformDetails(userId, platform, signal), data => {
      setState({ key, data, loading: false, error: "" });
      const rows = Array.isArray(data) ? data : [data];
      return rows.some(row => ["PENDING", "SYNCING"].includes(row?.status));
    }, error => setState(current => ({ ...current, loading: false, error: error.message || "公开记录暂不可用" })));
  }, [userId, platform, enabled, revision, key]);
  async function sync() {
    if (!userId || !enabled) return;
    try {
      await getPlatformDetails(userId, platform, undefined, true);
      setRevision(value => value + 1);
    } catch { setState(current => ({ ...current, error: "同步请求未成功，请稍后重试" })); }
  }
  return { ...(enabled && state.key === key ? state : { data: null, loading: Boolean(userId), error: "" }), reload: () => setRevision(value => value + 1), sync };
}
