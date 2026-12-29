import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { Play, RefreshCw } from "lucide-react";
import { getManagedTasks, triggerTask } from "../../api/admin";
import "./AdminOperations.css";

const states = { RUNNING: "执行中", SUCCESS: "成功", PARTIAL: "部分完成", SKIPPED: "跳过", FAILED: "失败", INTERRUPTED: "中断" };
const time = value => new Date(value).toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false });

function TaskCard({ task, run, busy }) {
  const latest = task.history[0];
  const state = task.running ? "RUNNING" : latest?.state;
  return (
    <article>
      <div className="ops-row">
        <div>
          <h2>{task.title}</h2>
          <small>{task.enabled ? task.schedule : "已关闭 · 在训练看板中开启统计"}</small>
        </div>
        {task.key === "archive" ? <Link className="ops-action" to="/admin/daily?tab=contests">同步与进度</Link>
          : task.key === "abc" && !task.enabled ? <Link className="ops-action" to="/admin/training/weekly">ABC 管理</Link>
          : <button type="button" disabled={!task.enabled || task.running || busy} onClick={() => run(task)}
          aria-label={"执行" + task.title}><Play size={16} aria-hidden="true" />立即执行</button>}
      </div>
      <div className="ops-result">
        <span data-state={state}>{states[state] || "暂无记录"}</span>
        {latest && <><small>{time(latest.started)}</small><span>{latest.detail}</span></>}
      </div>
      {latest && <details>
        <summary>执行记录 · 最近 {task.history.length} 次</summary>
        {task.history.map((item, index) => (
          <div className="ops-log" key={index}>
            <small>{time(item.started)} · {item.source === "MANUAL" ? "手动" : "自动"}</small>
            <span data-state={item.state}>{states[item.state]}</span>
            <span>{item.detail}{item.finished != null && " · " + ((item.finished - item.started) / 1000).toFixed(1) + " 秒"}</span>
          </div>
        ))}
      </details>}
    </article>
  );
}

export default function AdminTasksPage() {
  const [tasks, setTasks] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const request = useRef(null);
  const running = tasks?.some(t => t.running);
  const refresh = useCallback(async (force = false) => {
    if (document.hidden || (request.current && force !== true)) return;
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    try {
      const result = await getManagedTasks(controller.signal);
      if (controller.signal.aborted) return;
      if (result.code !== 200) {
        if (result.code === 401 || result.code === 403) setTasks(null);
        setError(result.message || "读取任务失败");
        return;
      }
      setTasks(result.data);
      setError("");
    } catch {
      if (!controller.signal.aborted) setError("暂时无法读取任务，请重试。");
    } finally {
      if (request.current === controller) request.current = null;
    }
  }, []);

  useEffect(() => {
    refresh();
    document.addEventListener("visibilitychange", refresh);
    return () => {
      document.removeEventListener("visibilitychange", refresh);
      request.current?.abort();
      request.current = null;
    };
  }, [refresh]);
  useEffect(() => {
    if (!running) return;
    const timer = setInterval(() => { if (!document.hidden) refresh(); }, 5000);
    return () => clearInterval(timer);
  }, [running, refresh]);

  async function run(task) {
    if (!window.confirm("立即执行「" + task.title + "」？" + (task.key === "daily" ? "只补齐缺题，不重抽已有题目。" : ""))) return;
    setBusy(true);
    try {
      const result = await triggerTask(task.key);
      setNotice(result.code === 200 ? task.title + "已受理，请查看执行记录。" : result.message || "任务未启动");
    } catch {
      setNotice("未能确认执行状态，请先刷新记录。");
    } finally {
      setBusy(false);
      refresh(true);
    }
  }

  return (
    <div className="admin-operations">
      <header className="ops-row">
        <div>
          <small>执行时间为北京时间 · 运行中每 5 秒刷新 · 每项显示最近 10 次</small>
        </div>
        <button type="button" onClick={() => refresh(true)}><RefreshCw aria-hidden="true" size={16} />刷新</button>
      </header>
      {error && <p role="alert">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {!tasks && !error && <p role="status">正在读取任务…</p>}
      {tasks?.map(task => <TaskCard task={task} run={run} busy={busy} key={task.key} />)}
    </div>
  );
}
