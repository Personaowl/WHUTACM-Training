package com.whut.training.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/** Read-only aggregates. No external calls, log details, task arguments or account identifiers. */
@Component
public class OperationsMetrics {
    private final JdbcTemplate jdbc;
    private final Map<String, ThreadPoolTaskExecutor> pools;
    private final WeeklyBriefingPublisher briefing;

    public OperationsMetrics(JdbcTemplate jdbc, Map<String, ThreadPoolTaskExecutor> pools, WeeklyBriefingPublisher briefing) {
        this.jdbc = jdbc;
        this.pools = pools;
        this.briefing = briefing;
    }

    public record Worker(String name, int active, int capacity, int queued, int queueCapacity) {}
    public record Tasks(long total, long succeeded, long failed, long partial, long skipped, long running) {}
    public record Audit(long total, long failed, long unconfirmed) {}
    public record Summary(List<Worker> workers, Tasks tasks, Audit audit, boolean briefingEnabled) {}

    Summary snapshot() {
        long since = System.currentTimeMillis() - Duration.ofDays(1).toMillis();
        var tasks = jdbc.queryForObject("""
                SELECT COUNT(*), COUNT(CASE WHEN state='SUCCESS' THEN 1 END),
                       COUNT(CASE WHEN state IN ('FAILED','INTERRUPTED') THEN 1 END),
                       COUNT(CASE WHEN state='PARTIAL' THEN 1 END),
                       COUNT(CASE WHEN state='SKIPPED' THEN 1 END),
                       COUNT(CASE WHEN state='RUNNING' THEN 1 END)
                FROM managed_task_run WHERE started_ms>=?
                """, (rs, n) -> new Tasks(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                rs.getLong(5), rs.getLong(6)), since);
        var audit = jdbc.queryForObject("""
                SELECT COUNT(*), COUNT(CASE WHEN http_status>=400 THEN 1 END), COUNT(*)-COUNT(http_status)
                FROM admin_audit WHERE created_ms>=?
                """, (rs, n) -> new Audit(rs.getLong(1), rs.getLong(2), rs.getLong(3)), since);
        var workers = pools.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(entry -> {
            var pool = entry.getValue();
            return new Worker(entry.getKey(), pool.getActiveCount(), pool.getMaxPoolSize(),
                    pool.getQueueSize(), pool.getQueueCapacity());
        }).toList();
        return new Summary(workers, tasks, audit, briefing.enabled());
    }
}
