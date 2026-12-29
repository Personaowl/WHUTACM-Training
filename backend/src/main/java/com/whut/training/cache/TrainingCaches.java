package com.whut.training.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.whut.training.domain.dto.HomeOverview;
import com.whut.training.domain.dto.LeaderboardItem;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.LongFunction;
import java.util.function.Supplier;

import static com.whut.training.cache.CacheRevisions.Region.*;

/** Shared database projections only. No credentials, personal profiles or admin results in these caches. */
@Component
public final class TrainingCaches {
    private record Home(long revision, LocalDate date, int limit) {}
    private record Page(long revision, int limit, int offset) {}

    private static final int MAX_WEIGHT = 4 * 1024 * 1024;
    private static final int MAX_PAGES = 16;
    private final CacheRevisions revisions;
    private final Cache<Home, HomeOverview> home;
    private final Cache<Page, List<LeaderboardItem>> pages;
    private final Cache<Long, Integer> totals;
    private final Cache<Long, List<String>> tags;
    private final boolean homeEnabled;
    private final boolean rankingEnabled;

    @Autowired
    public TrainingCaches(CacheRevisions revisions,
                          @Value("${app.home.cache-ms:3000}") long homeMillis,
                          @Value("${app.leaderboard.cache-ms:3000}") long rankingMillis) {
        this(revisions, homeMillis, rankingMillis, Ticker.systemTicker());
    }

    public TrainingCaches(CacheRevisions revisions, long homeMillis, long rankingMillis, Ticker ticker) {
        this.revisions = revisions;
        homeEnabled = homeMillis > 0;
        rankingEnabled = rankingMillis > 0;
        home = local(ticker, homeMillis).maximumSize(4).build();
        tags = local(ticker, 60_000).maximumSize(1).build();
        totals = local(ticker, rankingMillis).maximumSize(1).build();
        pages = local(ticker, rankingMillis).maximumWeight(MAX_WEIGHT)
                .weigher((Page key, List<LeaderboardItem> rows) ->
                        Math.max(MAX_WEIGHT / MAX_PAGES, weight(rows)))
                .executor(Runnable::run).build();
    }

    private static Caffeine<Object, Object> local(Ticker ticker, long millis) {
        return Caffeine.newBuilder().ticker(ticker).recordStats()
                .expireAfterWrite(Math.max(0, millis), TimeUnit.MILLISECONDS);
    }

    @Autowired
    void bindMetrics(MeterRegistry meters) {
        CaffeineCacheMetrics.monitor(meters, home, "home");
        CaffeineCacheMetrics.monitor(meters, pages, "ranking-pages");
        CaffeineCacheMetrics.monitor(meters, totals, "ranking-total");
        CaffeineCacheMetrics.monitor(meters, tags, "practice-tags");
    }

    public HomeOverview overview(LocalDate date, int limit, Supplier<HomeOverview> load) {
        if (!homeEnabled || inTransaction()) return load.get();
        return home.get(new Home(revisions.current(HOME), date, limit), key -> load.get());
    }

    public List<String> practiceTags(Supplier<List<String>> load) {
        if (inTransaction()) return load.get();
        return tags.get(revisions.current(TAGS), key -> load.get());
    }

    public int rankingTotal(IntSupplier load) {
        if (!rankingEnabled || inTransaction()) return load.getAsInt();
        return totals.get(revisions.current(RANKING), key -> load.getAsInt());
    }

    /** The same immutable revision keys both Caffeine and Redis, even if a write races the load. */
    public List<LeaderboardItem> rankingPage(int limit, int offset, Supplier<List<LeaderboardItem>> database,
                                              LongFunction<List<LeaderboardItem>> loadShared) {
        if (!rankingEnabled || inTransaction()) return database.get();
        var page = new Page(revisions.current(RANKING), limit, offset);
        return pages.get(page, key -> loadShared.apply(key.revision()));
    }

    private static boolean inTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    public static boolean cacheable(List<LeaderboardItem> rows) {
        return weight(rows) <= MAX_WEIGHT;
    }

    private static int weight(List<LeaderboardItem> rows) {
        long bytes = 0;
        for (var row : rows) {
            bytes += 128L + textBytes(row.getAvatarUrl()) + textBytes(row.getUsername()) + textBytes(row.getDisplayName());
            if (bytes > MAX_WEIGHT) return MAX_WEIGHT + 1;
        }
        return (int) bytes;
    }

    private static long textBytes(String value) {
        return value == null ? 0 : 2L * value.length();
    }
}
