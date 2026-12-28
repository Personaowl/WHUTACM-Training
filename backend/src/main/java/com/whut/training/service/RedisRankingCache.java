package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.LeaderboardItem;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.LongSupplier;

/** Optional second level for shared leaderboard pages, never user sessions or admin data. */
@Component
public class RedisRankingCache {
    private static final Logger log = LoggerFactory.getLogger(RedisRankingCache.class);
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int TTL_SECONDS = 120;
    // Ranking revisions are local to this JVM. Don't reuse revision 0 after restarting.
    private final String prefix = "whut:rank:v1:" + UUID.randomUUID() + ":";
    private final ObjectMapper mapper;
    private final JedisPool pool;
    private final LongSupplier clock;
    private final LongAdder hits = new LongAdder(), misses = new LongAdder(), errors = new LongAdder();
    private volatile long retryAfter;

    @Autowired
    public RedisRankingCache(ObjectMapper mapper, @Value("${WHUT_REDIS_ENABLED:false}") boolean enabled,
                             @Value("${WHUT_REDIS_PASSWORD:}") String password) {
        this(mapper, enabled && !password.isBlank() ? connect(password) : null, System::nanoTime);
        if (enabled && pool == null) log.warn("Redis cache disabled: missing credentials");
    }

    RedisRankingCache(ObjectMapper mapper, JedisPool pool, LongSupplier clock) {
        this.mapper = mapper;
        this.pool = pool;
        this.clock = clock;
        this.retryAfter = clock.getAsLong();
    }

    private static JedisPool connect(String password) {
        var config = new JedisPoolConfig();
        config.setMaxTotal(3);
        config.setMaxIdle(2);
        config.setBlockWhenExhausted(false);
        var client = DefaultJedisClientConfig.builder().user("whut").password(password)
                .connectionTimeoutMillis(80).socketTimeoutMillis(100).build();
        return new JedisPool(config, new HostAndPort("127.0.0.1", 6379), client);
    }

    private boolean ready() {
        return pool != null && clock.getAsLong() - retryAfter >= 0;
    }

    private void failed(Exception failure) {
        errors.increment();
        retryAfter = clock.getAsLong() + Duration.ofSeconds(30).toNanos();
        log.warn("Redis cache paused for 30s: {}", failure.getClass().getSimpleName());
    }

    private byte[] key(long revision, int limit, int offset) {
        return (prefix + revision + ":" + limit + ":" + offset).getBytes(StandardCharsets.US_ASCII);
    }

    public List<LeaderboardItem> read(long revision, int limit, int offset) {
        if (!ready()) return null;
        try {
            byte[] payload;
            try (var connection = pool.getResource()) {
                payload = connection.get(key(revision, limit, offset));
            }
            if (payload != null && payload.length <= MAX_BYTES) {
                var rows = List.of(mapper.readValue(payload, LeaderboardItem[].class));
                if (rows.size() <= limit && rows.stream().allMatch(row -> row.getUserId() != null
                        && row.getUsername() != null && row.getTotalPoints() != null)) {
                    hits.increment();
                    return rows;
                }
            }
            misses.increment();
        } catch (IOException | RuntimeException failure) {
            failed(failure);
        }
        return null;
    }

    public void write(long revision, int limit, int offset, List<LeaderboardItem> rows) {
        if (!ready()) return;
        try {
            byte[] payload = mapper.writeValueAsBytes(rows);
            if (payload.length > MAX_BYTES) return;
            try (var connection = pool.getResource()) {
                connection.setex(key(revision, limit, offset), TTL_SECONDS, payload);
            }
        } catch (IOException | RuntimeException failure) {
            failed(failure);
        }
    }

    public record Stats(String state, long hits, long misses, long errors) {}

    public Stats stats() {
        if (ready()) {
            try (var connection = pool.getResource()) {
                connection.ping();
            } catch (RuntimeException failure) {
                failed(failure);
            }
        }
        return new Stats(pool == null ? "DISABLED" : ready() ? "UP" : "BYPASS",
                hits.sum(), misses.sum(), errors.sum());
    }

    @PreDestroy
    void close() {
        if (pool != null) pool.close();
    }
}
