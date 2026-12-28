package com.whut.training.service;

import com.whut.training.domain.dto.ContestArchive.Snapshot;
import com.whut.training.repository.ContestArchiveRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
@ConditionalOnProperty(name = "contests.warmup-enabled", havingValue = "true", matchIfMissing = true)
public class ContestArchiveJob {
    private static final Logger log = LoggerFactory.getLogger(ContestArchiveJob.class);
    private final ContestArchiveRepository archive;
    private final PublicContestClient client;
    private final Executor executor;
    private final AtomicBoolean running = new AtomicBoolean();

    public ContestArchiveJob(ContestArchiveRepository archive, PublicContestClient client,
                             @Qualifier("contestFetchExecutor") Executor executor) {
        this.archive = archive;
        this.client = client;
        this.executor = executor;
    }

    // Periodic catch-up covers restarts, newly finished contests and delayed publication.
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Shanghai")
    @Scheduled(initialDelay = 30000, fixedDelay = 900000)
    public void schedule() {
        if (!running.compareAndSet(false, true)) return;
        try {
            executor.execute(() -> {
                try { refresh(Instant.now()); }
                catch (RuntimeException error) { log.warn("Contest archive sync failed", error); }
                finally { running.set(false); }
            });
        } catch (RuntimeException error) {
            running.set(false);
            throw error;
        }
    }

    void refresh(Instant time) {
        long now = time.getEpochSecond();
        var local = time.atZone(ZoneId.of("Asia/Shanghai"));
        var daily = local.toLocalDate().atTime(5, 0).atZone(local.getZone());
        archive.expire(now);
        var handles = new HashMap<String, Set<String>>();
        for (var contest : archive.due(now, (local.isBefore(daily) ? daily.minusDays(1) : daily).toEpochSecond())) {
            if (Thread.currentThread().isInterrupted()) return;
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
                return;
            } catch (Exception e) {
                log.warn("Contest archive unavailable platform={} id={} cause={}",
                        contest.platform(), contest.contestId(), e.getClass().getSimpleName());
                snapshot = new Snapshot(null, null);
            }
            archive.update(contest, snapshot, now);
        }
    }
}
