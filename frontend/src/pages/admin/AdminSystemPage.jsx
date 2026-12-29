import { Link } from "react-router-dom";
import { Cpu, HardDrive, MemoryStick, Microchip, Pause, Play, RefreshCw } from "lucide-react";
import useSystemSnapshot from "./useSystemSnapshot";
import SystemHistory from "./SystemHistory";
import { useState } from "react";
import "./AdminSystemPage.css";

const names = { CODEFORCES: "Codeforces", ATCODER: "AtCoder", NOWCODER: "牛客", LUOGU: "洛谷" };
const cacheNames = {
  home: "首页概览",
  "cf-profile": "CF 资料",
  "ranking-pages": "排行榜分页",
  "ranking-total": "排行榜人数",
  "practice-tags": "练习标签",
};
const number = value => Number.isFinite(value) ? value.toLocaleString("zh-CN", { maximumFractionDigits: 1 }) : "—";
const millis = value => value == null ? "暂无样本" : number(value) + " ms";
function bytes(value) {
  if (!Number.isFinite(value) || value < 0) return "—";
  if (value < 1024) return value + "\u00a0B";
  if (value < 2 ** 20) return number(value / 1024) + "\u00a0KiB";
  if (value < 2 ** 30) return number(value / 2 ** 20) + "\u00a0MiB";
  const gib = value / 2 ** 30;
  return gib.toLocaleString("zh-CN", { maximumFractionDigits: gib < 10 ? 2 : 1 }) + "\u00a0GiB";
}

function MemoryDetails({ memory }) {
  const { available, cached, swap, processRss } = memory;
  const swapText = !swap ? "—" : swap.total === 0 ? "未启用" : bytes(swap.used) + " / " + bytes(swap.total);
  return (
    <section className="ops-memory">
      <h2>内存明细
        <small>{available != null ? "已用 = 总量 − 可用，部分文件缓存可回收" : "未提供可用量，已用按总量减空闲计算，可能包含缓存"}</small>
      </h2>
      <dl>
        <div><dt>系统可用</dt><dd>{bytes(available)}</dd></div>
        <div><dt>文件缓存</dt><dd>{bytes(cached)}</dd></div>
        <div><dt>后端进程常驻（RSS）</dt><dd>{bytes(processRss)}</dd></div>
        <div><dt>Swap 已用 / 总量</dt><dd>{swapText}</dd></div>
      </dl>
    </section>
  );
}

function Resource({ title, icon: Icon, space, ratio, detail }) {
  const usage = space ? space.used / space.total : ratio;
  const percent = Number.isFinite(usage) ? usage * 100 : null;
  return (
    <section className="ops-resource">
      <h2><Icon size={18} aria-hidden="true" />{title}</h2>
      <strong>{percent == null ? "—" : number(percent) + "%"}</strong>
      <div className="ops-track" aria-hidden="true">
        <span style={{ width: (percent ?? 0) + "%" }} />
      </div>
      <small>{space ? bytes(space.used) + " / " + bytes(space.total) : detail ?? "当前环境不提供"}</small>
    </section>
  );
}

function Stats({ title, rows }) {
  return (
    <section className="ops-stats">
      <h2>{title}</h2>
      <dl>{rows.map(([label, value]) => (
        <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
      ))}</dl>
    </section>
  );
}

function Source({ source }) {
  const { state, calls, failures, platform } = source;
  const status = state === "OPEN" ? "熔断中" : state === "HALF_OPEN" ? "恢复探测"
    : !calls ? "暂无样本" : failures ? "有失败" : "未见异常";
  return (
    <div className="ops-source">
      <b>{names[platform]}</b>
      <span data-alert={failures > 0 || state !== "CLOSED"}>{status}</span>
      <small>{calls ? `近 ${calls} 次 · ${failures} 次失败` : "等待赛程同步"}</small>
    </div>
  );
}

function RedisStats({ redis }) {
  const total = redis.hits + redis.misses;
  const state = { UP: "已连接", DISABLED: "未启用", BYPASS: "暂时回退至数据库" };
  return (
    <Stats title="Redis · 排行榜二级缓存" rows={[
      ["连接状态", state[redis.state] ?? "未知"],
      ["查询命中率", total ? `${number(redis.hits * 100 / total)}%（${number(redis.hits)} / ${number(total)}）` : "暂无样本"],
      ["累计异常", number(redis.errors)],
    ]} />
  );
}

const serviceNames = {
  "whut-acm-backend": "Spring Boot", "whut-cache-redis-1": "Redis",
  "whut-messaging-rabbit-1": "RabbitMQ", "whut-monitoring-prometheus-1": "Prometheus",
  "whut-monitoring-grafana-1": "Grafana", "whut-monitoring-node-1": "Node Exporter",
  "whut-monitoring-probe-1": "Blackbox Exporter",
};
const statuses = {
  healthy: "健康", running: "运行中", unhealthy: "不健康", starting: "启动中",
  restarting: "重启中", exited: "已停止", dead: "异常退出", paused: "已暂停", created: "未启动",
};
const results = { success: "发布成功", failed: "发布失败", "rolled-back": "已回滚", "rollback-failed": "回滚失败", baseline: "初始版本" };
const scopes = { backend: "后端", frontend: "前端", full: "全量", none: "无业务变更" };
const localTime = value => new Date(value).toLocaleString("zh-CN", { hour12: false, timeZone: "Asia/Shanghai" });

function Runtime({ host }) {
  if (!host) return <p className="ops-note">暂无宿主机快照，以下为应用自身指标。</p>;
  const { release, containers } = host;
  const issues = containers.filter(c => !["healthy", "running"].includes(c.state)).length;
  return (
    <section className="ops-runtime">
      <header>
        <h2>服务运行状态 <small>{host.stale ? "快照已过期" : "每分钟采集"} · {localTime(host.sampledAt)}</small></h2>
        <span className="ops-state" data-warn={host.stale || issues > 0}>
          {host.stale ? "请检查采集服务" : issues ? issues + " 项需检查" : containers.length + " 个容器运行中"}
        </span>
      </header>
      <div className="ops-release">
        <span>当前版本 <b>{host.version || "—"}</b></span>
        {release && <>
          <span data-warn={!["success", "baseline"].includes(release.result)}>最近发布 · {results[release.result]} · {scopes[release.scope] || "未知范围"}</span>
          {release.target !== host.version && <span>目标 {release.target}</span>}
          <span>{localTime(release.at)} · {release.seconds} 秒</span>
        </>}
      </div>
      <div className="ops-fleet">
        {containers.map(c => <div key={c.name}>
          <strong>{serviceNames[c.name] ?? c.name}</strong>
          <span className="ops-state" data-warn={!["running", "healthy"].includes(c.state)}>{statuses[c.state] || "未采集"}</span>
          <small>CPU <b>{c.cpu == null ? "—" : c.cpu + "%"}</b></small>
          <small>内存 <b>{c.memory || "—"}</b> / {c.limit || "—"}</small>
        </div>)}
      </div>
    </section>
  );
}

const workerNames = {
  codeforcesBackgroundExecutor: "CF 资料刷新", contestFetchExecutor: "赛程与归档",
  dailyCheckInExecutor: "每日打卡", opsExecutor: "运维任务",
  platformDetailExecutor: "平台详情", platformStatisticsExecutor: "平台统计",
};

function OperationsSummary({ operations }) {
  if (!operations) return null;
  const { tasks, audit, workers } = operations;
  return (
    <section className="ops-summary">
      <header>
        <h2>后台运行概览 <small>近 24 小时</small></h2>
        <small>按任务开始、操作发起时间统计</small>
      </header>
      <div className="ops-digest">
        <Link to="/admin/tasks" data-warn={tasks.failed + tasks.partial > 0}>
          <strong>任务 {number(tasks.total)} 次 · {number(tasks.succeeded)} 成功</strong>
          <span>失败或中断 {tasks.failed} · 部分完成 {tasks.partial} · 跳过 {tasks.skipped} · 执行中 {tasks.running}</span>
          <b>查看任务中心 →</b>
        </Link>
        <Link to="/admin/audit" data-warn={audit.failed + audit.unconfirmed > 0}>
          <strong>管理操作 {number(audit.total)} 次</strong>
          <span>请求失败 {audit.failed} · 结果未确认 {audit.unconfirmed}</span>
          <b>查看操作审计 →</b>
        </Link>
      </div>
      <details>
        <summary>实时线程池 · {workers.reduce((sum, row) => sum + row.queued, 0)} 项排队</summary>
        <div className="ops-fleet">
          {workers.map(row => <div key={row.name}>
            <strong>{workerNames[row.name] || row.name}</strong>
            <span className="ops-state" data-warn={row.queued >= row.queueCapacity}>
              {row.queued >= row.queueCapacity ? "队列已满" : row.queued ? "排队中" : row.active ? "运行中" : "空闲"}
            </span>
            <small>忙碌线程 {row.active} / {row.capacity} · 排队 {row.queued} / {row.queueCapacity}</small>
          </div>)}
        </div>
      </details>
    </section>
  );
}

function Snapshot({ data, paused, refreshKey }) {
  const { api, cf, checkIns, pool, host, uptimeSeconds: seconds } = data;
  const queue = host?.stale ? null : host?.queue;
  const mysql = host?.stale ? null : host?.mysql;
  const physical = host?.availableBytes != null && host.totalBytes > 0 && !host.stale
    ? { total: host.totalBytes, used: host.totalBytes - host.availableBytes } : null;
  return (
    <>
      <div className="ops-resources">
        <Resource title="CPU 使用率" icon={Cpu} ratio={data.cpu} detail={data.processors + " 个可用逻辑核心"} />
        <Resource title={physical ? "宿主机内存" : "JVM 可见内存"} icon={MemoryStick} space={physical ?? data.memory} />
        <Resource title="JVM 堆内存" icon={Microchip} space={data.heap} />
        <Resource title="应用所在磁盘" icon={HardDrive} space={data.disk} />
      </div>
      {data.memory && <MemoryDetails memory={data.memory} />}
      <OperationsSummary operations={data.operations} />
      <Runtime host={host} />
      <div className="ops-groups">
        <Stats title="JVM · 垃圾回收" rows={[
          ["累计回收", number(data.gc?.count)], ["累计耗时", millis(data.gc?.elapsedMs)],
          ["JVM 可见内存", bytes(data.memory?.used) + " / " + bytes(data.memory?.total)],
        ]} />
        <Stats title="MySQL · 性能" rows={[
          ["累计语句数", number(mysql?.statements)], ["平均执行", millis(mysql?.meanMs)],
          ["平均取连接", millis(data.acquireMs)],
        ]} />
        {data.redis && <RedisStats redis={data.redis} />}
        <Stats title="RabbitMQ · 周报" rows={[
          ["周报发布", data.operations?.briefingEnabled ? "已启用" : "未启用"],
          ["待消费", number(queue?.ready)], ["消费者未确认", number(queue?.unacked)],
          ["消费者", queue?.consumers === 0 ? "0 · 暂未接入" : number(queue?.consumers)],
        ]} />
      </div>
      <p className="ops-note">容器 CPU 以单核为 100%。MySQL 为性能摘要中的业务库语句均值，连接耗时由应用单独统计。宿主机采集缺失或过期时，队列及 MySQL 性能数据显示「—」。</p>
      <SystemHistory paused={paused} refreshKey={refreshKey} />
      <div className="ops-groups">
        <Stats title="应用与数据库" rows={[
          ["运行时长", `${Math.floor(seconds / 86400)} 天 ${Math.floor(seconds / 3600) % 24} 时 ${Math.floor(seconds / 60) % 60} 分`],
          ["JVM 线程", number(data.threads)],
          ["活跃连接 / 上限", number(pool.active) + " / " + number(pool.max)],
          ["等待连接", number(pool.pending)],
        ]} />
        <Stats title="业务接口" rows={[
          ["请求总数", number(api.requests)], ["平均响应", millis(api.meanMs)],
          ["服务端错误（5xx）", number(api.errors)],
          ["错误率", api.requests ? number(100 * api.errors / api.requests) + "%" : "暂无样本"],
        ]} />
        <Stats title="Codeforces 队列" rows={[
          ["当前排队", number(cf.pending)], ["平均等待", millis(cf.waitMs)],
          ["平均执行", millis(cf.executionMs)], ["累计超时", number(cf.timeouts)],
        ]} />
        {checkIns && <Stats title="打卡与补交队列" rows={[
          ["排队 / 处理中", number(checkIns.pending) + " / " + number(checkIns.running)],
          ["任务成功 / 失败", number(checkIns.succeeded) + " / " + number(checkIns.failed)],
          ["复用已有任务", number(checkIns.reused)],
          ["拒绝入队", number(checkIns.rejected)],
        ]} />}
      </div>
      <section className="ops-sources">
        <h2>赛程同步 <small>各平台最近至多 5 次抓取</small></h2>
        <div>{data.schedules.map(source => <Source key={source.platform} source={source} />)}</div>
      </section>
      <Stats title="本地缓存 · 查询命中率" rows={data.caches.map(({ name, hits, misses }) => {
        const total = hits + misses;
        return [cacheNames[name] ?? name, total
          ? `${number(hits * 100 / total)}%（${number(hits)} / ${number(total)}）` : "暂无样本"];
      })} />
      <p className="ops-note">内存明细按 JVM 可见范围统计。RSS 是后端进程驻留在物理内存中的大小，与 JVM 堆有重叠，不能相加。请求、缓存和队列耗时从本次启动起累计，接口统计不含健康检查和监控轮询。Redis 仅统计本地缓存未命中后发起的榜单查询。</p>
    </>
  );
}

export default function AdminSystemPage() {
  const { snapshot, busy, error, paused, setPaused, refresh } = useSystemSnapshot();
  const [refreshKey, setRefreshKey] = useState(0);
  const Toggle = paused ? Play : Pause;
  return (
    <div className="ops-monitor">
      <header>
        <div>
          <p className="ops-note">
            {paused ? "已暂停自动刷新" : "实时指标每 15 秒刷新"}
            {snapshot && " · 采样于 " + localTime(snapshot.sampledAt) + " 北京时间"}
          </p>
        </div>
        <div className="ops-controls">
          <button type="button" onClick={() => setPaused(!paused)}>
            <Toggle size={16} aria-hidden="true" />{paused ? "恢复刷新" : "暂停刷新"}
          </button>
          <button type="button" disabled={busy} onClick={() => { refresh(); setRefreshKey(key => key + 1); }}>
            <RefreshCw size={16} aria-hidden="true" />{busy ? "刷新中…" : "立即刷新"}
          </button>
        </div>
      </header>
      {error && <p role="alert">{error}{snapshot && " 当前保留上一次采样，数据可能过期。"}</p>}
      {snapshot ? <Snapshot data={snapshot} paused={paused} refreshKey={refreshKey} /> : !error && <p role="status">正在读取运行指标…</p>}
    </div>
  );
}
