package com.whut.training.service;

import com.sun.management.OperatingSystemMXBean;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

import java.io.File;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Fixed aggregate metrics only: never serialize actuator beans, routes, environment or credentials. */
@Service
public class SystemMonitor {
    private final MeterRegistry meters;
    private final ScheduleGuard schedules;

    private final RedisRankingCache redis;
    private final DailyCheckInJobService checkIns;
    private final OperationsMetrics operations;

    public SystemMonitor(MeterRegistry meters, ScheduleGuard schedules, RedisRankingCache redis,
                         DailyCheckInJobService checkIns, OperationsMetrics operations) {
        this.operations = operations;
        this.checkIns = checkIns;
        this.redis = redis;
        this.meters = meters;
        this.schedules = schedules;
    }

    public record Space(long used, long total) {}
    public record Memory(long used, long total, Long available, Long cached, Space swap, Long processRss) {}
    public record Api(long requests, long errors, Double meanMs) {}
    public record Pool(Double active, Double max, Double pending) {}
    public record Queue(Double pending, Double waitMs, Double executionMs, Double timeouts) {}
    public record Cache(String name, Long hits, Long misses) {}
    public record Gc(long count, long elapsedMs) {}
    public record Snapshot(Instant sampledAt, long uptimeSeconds, int processors, Double cpu,
                           Memory memory, Space heap, Space disk, int threads, Pool pool, Api api,
                           Queue cf, List<Cache> caches, List<ScheduleGuard.Source> schedules,
                           RedisRankingCache.Stats redis, DailyCheckInJobService.Stats checkIns, Gc gc, HostStatus host,
                           Double acquireMs, OperationsMetrics.Summary operations) {}

    public Snapshot snapshot() {
        var os = ManagementFactory.getOperatingSystemMXBean();
        Double cpu = null;
        Memory memory = null;
        if (os instanceof OperatingSystemMXBean system) {
            double load = system.getCpuLoad();
            if (load >= 0 && load <= 1) cpu = load;
            memory = MemorySampler.sample(system);
        }
        var volume = new File(".");
        long capacity = volume.getTotalSpace();
        var heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        var timeouts = meters.find("training.cf.timeouts").counter();
        return new Snapshot(Instant.now(), ManagementFactory.getRuntimeMXBean().getUptime() / 1000,
                os.getAvailableProcessors(), cpu, memory, space(heap.getUsed(), heap.getMax()),
                space(capacity - volume.getFreeSpace(), capacity),
                ManagementFactory.getThreadMXBean().getThreadCount(),
                new Pool(gauge("jdbc.connections.active"), gauge("jdbc.connections.max"),
                        gauge("hikaricp.connections.pending")), api(),
                new Queue(gauge("training.cf.pending"), mean("training.cf.wait"), mean("training.cf.execution"),
                        timeouts == null ? null : timeouts.count()),
                List.of(cache("home"), cache("cf-profile"), cache("ranking-pages"), cache("ranking-total"),
                        cache("practice-tags")), schedules.snapshot(), redis.stats(), checkIns.stats(),
                gc(), HostStatus.read(), mean("hikaricp.connections.acquire"), operations.snapshot());
    }

    private Gc gc() {
        long count = 0, elapsed = 0;
        for (var bean : ManagementFactory.getGarbageCollectorMXBeans()) {
            count += Math.max(0, bean.getCollectionCount());
            elapsed += Math.max(0, bean.getCollectionTime());
        }
        return new Gc(count, elapsed);
    }

    private Space space(long used, long total) {
        return total > 0 && used >= 0 && used <= total ? new Space(used, total) : null;
    }

    private Double gauge(String name) {
        var gauge = meters.find(name).gauge();
        double value = gauge == null ? Double.NaN : gauge.value();
        return Double.isFinite(value) ? value : null;
    }

    private Double mean(String name) {
        Timer timer = meters.find(name).timer();
        return timer == null || timer.count() == 0 ? null : timer.mean(TimeUnit.MILLISECONDS);
    }

    private Cache cache(String name) {
        return new Cache(name, lookups(name, "hit"), lookups(name, "miss"));
    }

    private Long lookups(String name, String result) {
        var counter = meters.find("cache.gets").tags("cache", name, "result", result).functionCounter();
        return counter == null ? null : (long) counter.count();
    }

    private Api api() {
        long count = 0, errors = 0;
        double ms = 0;
        for (Timer timer : meters.find("http.server.requests").timers()) {
            String uri = timer.getId().getTag("uri");
            if (uri == null || !uri.startsWith("/api/") || uri.equals("/api/health")
                    || (uri.startsWith("/api/admin/system") || uri.equals("/api/admin/contests/sync"))
                    && !"POST".equals(timer.getId().getTag("method"))) continue;
            long calls = timer.count();
            count += calls;
            ms += timer.totalTime(TimeUnit.MILLISECONDS);
            String status = timer.getId().getTag("status");
            if (status != null && status.startsWith("5")) errors += calls;
        }
        return new Api(count, errors, count == 0 ? null : ms / count);
    }
}
