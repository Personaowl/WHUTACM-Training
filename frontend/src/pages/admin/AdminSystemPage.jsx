import { Activity, Cpu, HardDrive, MemoryStick, Microchip, Pause, Play, RefreshCw } from "lucide-react";
import PageHeading from "../../components/ui/PageHeading";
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

function Snapshot({ data, paused, refreshKey }) {
  const { api, cf, checkIns, pool, uptimeSeconds: seconds } = data;
  return (
    <>
      <div className="ops-resources">
        <Resource title="CPU 使用率" icon={Cpu} ratio={data.cpu} detail={data.processors + " 个可用逻辑核心"} />
        <Resource title={data.memory && data.memory.available == null ? "系统内存（含缓存）" : "系统内存"} icon={MemoryStick} space={data.memory} />
        <Resource title="JVM 堆内存" icon={Microchip} space={data.heap} />
        <Resource title="应用所在磁盘" icon={HardDrive} space={data.disk} />
      </div>
      {data.memory && <MemoryDetails memory={data.memory} />}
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
      {data.redis && <RedisStats redis={data.redis} />}
      <p className="ops-note">资源按 JVM 可见范围统计。RSS 是后端进程驻留在物理内存中的大小，与 JVM 堆有重叠，不能相加。请求、缓存和队列耗时从本次启动起累计，接口统计不含健康检查和监控轮询。Redis 仅统计本地缓存未命中后发起的榜单查询。</p>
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
          <PageHeading title="系统监控" icon={Activity} />
          <p className="ops-note">
            {paused ? "已暂停自动刷新" : "实时指标每 15 秒刷新"}
            {snapshot && " · 采样于 " + new Date(snapshot.sampledAt).toLocaleString("zh-CN", { hour12: false })}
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
