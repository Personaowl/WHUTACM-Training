package com.whut.training.service;

import com.whut.training.repository.PlatformStatisticsSnapshotRepository;
import com.whut.training.service.PlatformStatisticsProvider.Statistics;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executor;

/** Local-first, single-flight refresh with bounded workers and failure backoff. No network on servlet threads. */
@Service
public class PublicPlatformStatisticsService {
    private final PlatformStatisticsSnapshotRepository snapshots;
    private final PublicPlatformStatisticsClient client;
    private final RefreshGate<RefreshGate.Account> refresh;
    private final boolean enabled;
    private final Duration ttl;
    private final Instant startedAt = Instant.now();

    public PublicPlatformStatisticsService(PlatformStatisticsSnapshotRepository snapshots, PublicPlatformStatisticsClient client,
            @Qualifier("platformStatisticsExecutor") Executor executor,
            @Value("${app.platform-statistics.enabled:true}") boolean enabled,
            @Value("${app.platform-statistics.cache-minutes:30}") long cacheMinutes) {
        this.snapshots = snapshots; this.client = client; this.refresh = new RefreshGate<>("platform-statistics", executor, 300, 30); this.enabled = enabled;
        this.ttl = Duration.ofMinutes(Math.max(1, cacheMinutes));
    }

    public Statistics read(Long userId, String platform, String account) {
        var key = new RefreshGate.Account(userId, platform, account);
        var snapshot = snapshots.find(userId, platform, account).orElse(null);
        var now = Instant.now();
        boolean failed = refresh.deferred(key);
        // Backfill pre-upgrade names/facts without waiting for the full TTL. A successful fetch
        // after startup, even with no available public fields, does not retrigger on every read.
        boolean nameBackfill = snapshot != null && ("luogu".equals(platform) || "nowcoder".equals(platform))
                && (snapshot.displayName() == null || snapshot.displayName().isBlank()) && snapshot.syncedAt().isBefore(startedAt);
        boolean profileBackfill = snapshot != null && snapshot.profileInfo() == null && snapshot.syncedAt().isBefore(startedAt);
        if (enabled && !failed && (snapshot == null || nameBackfill || profileBackfill || snapshot.syncedAt().plus(ttl).isBefore(now))) {
            refresh.submit(key, () -> snapshots.save(key.userId(), key.platform(), key.account(),
                    client.fetch(key.platform(), key.account())));
        }
        if (snapshot == null) {
            if (failed) throw new IllegalStateException("Platform statistics retry deferred");
            return null;
        }
        return new Statistics(snapshot.rating(), snapshot.maxRating(), snapshot.solvedCount(), snapshot.syncedAt(),
                snapshot.partial(), refresh.running(key), snapshot.displayName(), snapshot.profileInfo());
    }

}
