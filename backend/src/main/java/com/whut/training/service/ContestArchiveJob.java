package com.whut.training.service;

import com.whut.training.domain.dto.ContestArchive.Snapshot;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.ContestArchiveRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.*;
import java.util.concurrent.Executor;

@Component
public class ContestArchiveJob {
    private static final Logger log = LoggerFactory.getLogger(ContestArchiveJob.class);
    private final ContestArchiveRepository archive;
    private final PublicContestClient client;
    private final Executor executor;
    private final ContestService schedules;
    private final boolean automatic;
    private volatile boolean running;
    private volatile Status manual = new Status("IDLE", 0, 0, 0, List.of());

    public record Status(String phase, int processed, int total, int incomplete, List<String> failedPlatforms) {}

    public ContestArchiveJob(ContestArchiveRepository archive, PublicContestClient client,
                             @Qualifier("contestFetchExecutor") Executor executor, ContestService schedules,
                             @Value("${contests.warmup-enabled:true}") boolean automatic) {
        this.archive = archive;
        this.client = client;
        this.executor = executor;
        this.schedules = schedules;
        this.automatic = automatic;
    }

    // Periodic catch-up covers restarts, newly finished contests and delayed publication.
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Shanghai")
    @Scheduled(initialDelay = 30000, fixedDelay = 900000)
    public void schedule() {
        if (automatic) start(false);
    }

    public Status status() {
        return manual;
    }

    public Status syncNow() {
        start(true);
        return status();
    }

    private synchronized void start(boolean force) {
        if (running) {
            if (force) throw new BusinessException(409, "比赛同步已在运行，请稍后再试");
            return;
        }
        running = true;
        if (force) manual = new Status("SCHEDULES", 0, 0, 0, List.of());
        try {
            executor.execute(() -> {
                try {
                    if (force) {
                        var failed = schedules.refreshSchedules();
                        manual = new Status("DETAILS", 0, 0, 0, failed);
                    }
                    refresh(Instant.now(), force);
                    if (force) finish("DONE");
                } catch (RuntimeException error) {
                    if (force) finish("FAILED");
                    log.warn("Contest archive sync failed", error);
                } finally { running = false; }
            });
        } catch (RuntimeException error) {
            if (force) finish("FAILED");
            running = false;
            throw new BusinessException(503, "比赛同步队列繁忙，请稍后再试");
        }
    }

    private void finish(String phase) {
        manual = new Status(phase, manual.processed(), manual.total(), manual.incomplete(), manual.failedPlatforms());
    }

    void refresh(Instant time, boolean force) {
        long now = time.getEpochSecond();
        var local = time.atZone(ZoneId.of("Asia/Shanghai"));
        var daily = local.toLocalDate().atTime(5, 0).atZone(local.getZone());
        archive.expire(now);
        var handles = new HashMap<String, Set<String>>();
        var contests = force ? archive.ended(now).stream().filter(c -> !"LUOGU".equals(c.platform())).toList()
                : archive.due(now, (local.isBefore(daily) ? daily.minusDays(1) : daily).toEpochSecond());
        if (force) manual = new Status("DETAILS", 0, contests.size(), 0, manual.failedPlatforms());
        for (var contest : contests) {
            if (Thread.currentThread().isInterrupted()) throw new IllegalStateException("Sync interrupted");
            Set<String> eligible = handles.computeIfAbsent(contest.platform(), platform -> {
                var set = new HashSet<String>();
                archive.members(platform).forEach(m -> set.add(m.handle().toLowerCase(Locale.ROOT)));
                return set;
            });
            Snapshot snapshot;
            try {
                snapshot = client.fetch(contest.platform(), contest.contestId(), eligible);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Sync interrupted", e);
            } catch (Exception e) {
                log.warn("Contest archive unavailable platform={} id={} cause={}",
                        contest.platform(), contest.contestId(), e.getClass().getSimpleName());
                snapshot = new Snapshot(null, null);
            }
            archive.update(contest, snapshot, now);
            if (force) {
                boolean missing = snapshot.problems() == null ||
                        (!"NOWCODER".equals(contest.platform()) && snapshot.results() == null);
                manual = new Status("DETAILS", manual.processed() + 1, contests.size(),
                        manual.incomplete() + (missing ? 1 : 0), manual.failedPlatforms());
            }
        }
    }
}
