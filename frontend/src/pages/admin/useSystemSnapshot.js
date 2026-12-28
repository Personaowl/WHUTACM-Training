import { useCallback, useEffect, useRef, useState } from "react";
import { getSystemSnapshot } from "../../api/admin";

export default function useSystemSnapshot() {
  const [snapshot, setSnapshot] = useState(null);
  const [error, setError] = useState("");
  const [paused, setPaused] = useState(false);
  const [busy, setBusy] = useState(false);
  const request = useRef(null);

  const refresh = useCallback(async () => {
    if (request.current || document.hidden) return;
    const controller = new AbortController();
    request.current = controller;
    setBusy(true);
    try {
      const result = await getSystemSnapshot(controller.signal);
      if (controller.signal.aborted) return;
      if (result.code === 403 || result.code === 401) {
        setSnapshot(null);
        setPaused(true);
        setError("请使用超级管理员账号重新登录。");
      } else if (result.code === 200 && result.data) {
        setSnapshot(result.data);
        setError("");
      } else {
        setError("暂时无法获取监控数据。");
      }
    } catch {
      if (!controller.signal.aborted) setError("刷新失败，请检查网络后重试。");
    } finally {
      if (request.current === controller) {
        request.current = null;
        setBusy(false);
      }
    }
  }, []);

  useEffect(() => {
    let timer;
    function schedule() {
      window.clearInterval(timer);
      if (!paused && !document.hidden) {
        refresh();
        timer = window.setInterval(refresh, 15000);
      }
    }
    schedule();
    document.addEventListener("visibilitychange", schedule);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", schedule);
    };
  }, [paused, refresh]);

  useEffect(() => () => {
    request.current?.abort();
    request.current = null;
  }, []);

  return { snapshot, error, busy, refresh, paused, setPaused };
}
