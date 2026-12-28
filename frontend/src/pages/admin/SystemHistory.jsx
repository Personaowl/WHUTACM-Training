import { useEffect, useMemo, useRef, useState } from "react";
import { getSystemHistory } from "../../api/admin";
import { plotSeries, summarizeProbes } from "./historySeries";
import "./SystemHistory.css";

const periods = { "1h": "近 1 小时", "24h": "近 24 小时", "7d": "近 7 天" };
const metrics = {
  cpu: ["CPU 使用率", "%"], memory: ["系统内存", "%"],
  load: ["系统负载", ""], latency: ["站点探测耗时", " ms"],
};
const clock = new Intl.DateTimeFormat("zh-CN", {
  timeZone: "Asia/Shanghai", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", hourCycle: "h23",
});
const time = seconds => clock.format(seconds * 1000);
const format = (value, unit) => Number.isFinite(value)
  ? value.toLocaleString("zh-CN", { maximumFractionDigits: unit ? 1 : 2 }) + unit : "—";

function Trend({ data, metric }) {
  const [cursor, setCursor] = useState(null);
  const [expanded, setExpanded] = useState(false);
  const { end, step, values } = data;
  const [name, unit] = metrics[metric];
  const points = values[metric];
  const size = points.length;
  const index = cursor ?? size - 1;
  const at = i => time(end - (size - 1 - i) * step);
  const plot = useMemo(() => plotSeries(points, unit === "%"), [points, unit]);
  const { states, total, failed } = useMemo(() => summarizeProbes(values), [values]);
  const result = i => states[i] === "missing" ? "无探测数据"
    : (values.probes[i] - values.passed[i]) + " 次失败 / " + values.probes[i] + " 次探测";
  const hint = at(index) + " · " + name + " " + format(points[index], unit) + " · " + result(index);
  const x = (index + 0.5) / size * 100;
  return (
    <>
      <div className="history-caption">
        <b>{at(index)} · {format(points[index], unit)}</b>
        <span>{result(index)}</span>
        {plot && <span>区间峰值 {format(plot.peak, unit)}</span>}
      </div>
      <div className="history-axis" aria-hidden="true">
        <div className="history-scale">
          {[1, 0.5, 0].map(f => <span key={f}>{plot ? format(plot.max * f, unit) : ""}</span>)}
        </div>
        <div className="history-graph">
          {plot ? <svg viewBox="0 0 1000 150" preserveAspectRatio="none">
            {plot.segments.map(segment => <polyline key={segment[0][0]} fill="none" stroke="currentColor"
              strokeWidth="2.5" vectorEffect="non-scaling-stroke" strokeLinejoin="round" strokeLinecap="round"
              points={(segment.length === 1 ? [segment[0], segment[0]] : segment).join(" ")} />)}
          </svg> : <span className="ops-note">此时段暂无该指标样本</span>}
          <div className="history-strip">
            {states.map((state, i) => <i key={i} data-state={state} />)}
          </div>
          <div className="history-guide" style={{ left: x + "%" }}>
            {Number.isFinite(points[index]) && plot && <i style={{ bottom: points[index] / plot.max * 100 + "%" }} />}
          </div>
        </div>
      </div>
      <div className="history-scrubber">
        <input type="range" min="0" max={size - 1} value={index} aria-label={name + "，方向键查看各时段"}
          aria-valuetext={hint} onChange={e => setCursor(Number(e.target.value))}
          onPointerMove={e => {
            if (e.pointerType !== "mouse") return;
            const bounds = e.currentTarget.getBoundingClientRect();
            setCursor(Math.max(0, Math.min(size - 1, Math.floor((e.clientX - bounds.left) / bounds.width * size))));
          }}
          onPointerLeave={e => { if (e.pointerType === "mouse" && !e.currentTarget.matches(":focus-visible")) setCursor(null); }}
          onBlur={() => setCursor(null)} />
        <div className="history-times">
          <span>{at(-1)}</span><span>{at(size / 2 - 1)}</span><span>{time(end)}</span>
        </div>
      </div>
      <div className="history-legend">
        <b>HTTPS 健康探测</b>
        <span><i data-state="ok" />全部通过</span>
        <span><i data-state="failed" />有失败</span>
        <span><i data-state="missing" />无样本</span>
        <strong>{total ? "共 " + total.toLocaleString("zh-CN") + " 次，失败 " + failed + " 次" : "尚无探测记录"}</strong>
      </div>
      <details className="history-table" onToggle={event => setExpanded(event.currentTarget.open)}>
        <summary>查看时段明细</summary>
        {expanded && <div><table>
          <thead><tr><th>时段截止</th><th>{name}</th><th>站点健康</th></tr></thead>
          <tbody>{points.map((_, offset) => {
            const i = size - offset - 1;
            return <tr key={i}><td>{at(i)}</td><td>{format(points[i], unit)}</td><td>{result(i)}</td></tr>;
          })}</tbody>
        </table></div>}
      </details>
    </>
  );
}

export default function SystemHistory({ paused, refreshKey }) {
  const [range, setRange] = useState("1h");
  const [metric, setMetric] = useState("cpu");
  const [history, setHistory] = useState(null);
  const [error, setError] = useState("");
  const [retry, setRetry] = useState(0);
  const last = useRef(null);
  const data = history?.range === range ? history.data : null;

  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let busy = false;
    const key = [range, refreshKey, retry].join(":");
    async function update() {
      if (busy || document.hidden || (paused && last.current === key)) return;
      busy = true;
      try {
        const response = await getSystemHistory(range, signal);
        if (signal.aborted) return;
        if (response.code === 200 && response.data) {
          setHistory({ range, data: response.data });
          setError("");
        } else if ([401, 403].includes(response.code)) {
          setHistory(null);
          setError("请使用超级管理员账号重新登录。");
        } else {
          setError(response.code === 503 ? response.message : "历史数据暂不可用");
        }
      } catch {
        if (!signal.aborted) setError("无法读取历史数据，请检查网络。");
      } finally {
        if (!signal.aborted) last.current = key;
        busy = false;
      }
    }
    update();
    const timer = paused ? null : window.setInterval(update, 60000);
    document.addEventListener("visibilitychange", update);
    return () => {
      controller.abort();
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", update);
    };
  }, [range, paused, refreshKey, retry]);

  return (
    <section className="ops-history">
      <header>
        <h2>历史趋势</h2>
        <div role="group" aria-label="历史范围">
          {Object.entries(periods).map(([id, label]) => (
            <button key={id} aria-pressed={range === id} type="button"
              onClick={() => { if (id !== range) { setRange(id); setError(""); } }}>{label}</button>
          ))}
        </div>
      </header>
      {error && <p role="alert">{error}{data && " · 显示上次数据"}
        <button type="button" onClick={() => setRetry(i => i + 1)}>重试</button></p>}
      {data ? <>
        <div role="group" aria-label="历史指标">
          {Object.entries(metrics).map(([id, [label]]) =>
            <button key={id} type="button" aria-pressed={metric === id} onClick={() => setMetric(id)}>{label}</button>)}
        </div>
        <Trend key={range} data={data} metric={metric} />
        <p className="ops-note">北京时间 · 每 {data.step / 60} 分钟取均值 · 截至 {time(data.end)} · {paused ? "暂停刷新" : "每分钟刷新"}。断线处无样本，站点耗时包含网络和 TLS。</p>
      </> : !error && <p role="status">正在读取历史趋势…</p>}
    </section>
  );
}
