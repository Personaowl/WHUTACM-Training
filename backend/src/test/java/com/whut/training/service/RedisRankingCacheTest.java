package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.LeaderboardItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.exceptions.JedisConnectionException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RedisRankingCacheTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final AtomicLong clock = new AtomicLong();
    private final JedisPool pool = mock(JedisPool.class);
    private final Jedis jedis = mock(Jedis.class);
    private final RedisRankingCache cache = new RedisRankingCache(mapper, pool, clock::get);

    private List<LeaderboardItem> sample() {
        var row = new LeaderboardItem();
        row.setUserId(42L);
        row.setUsername("redis-test");
        row.setTotalPoints(2000);
        row.setLastCheckinAt(LocalDateTime.of(2026, 12, 28, 18, 5));
        return List.of(row);
    }

    @Test void pageRoundTripsWithTtlAndIsolationAfterRestart() {
        when(pool.getResource()).thenReturn(jedis);
        var key = ArgumentCaptor.forClass(byte[].class);
        var value = ArgumentCaptor.forClass(byte[].class);
        cache.write(7, 50, 0, sample());
        verify(jedis).setex(key.capture(), eq(120L), value.capture());
        when(jedis.get(key.getValue())).thenReturn(value.getValue());
        assertThat(cache.read(7, 50, 0)).usingRecursiveComparison().isEqualTo(sample());
        assertThat(cache.read(8, 50, 0)).isNull();
        assertThat(cache.read(7, 50, 50)).isNull();
        var restarted = new RedisRankingCache(mapper, pool, clock::get);
        assertThat(restarted.read(7, 50, 0)).isNull();
        assertThat(cache.stats()).isEqualTo(new RedisRankingCache.Stats("UP", 1, 2, 0));
    }

    @Test void unavailableRedisBypassesReadsAndWritesThenRecovers() {
        when(pool.getResource()).thenThrow(new JedisConnectionException("offline")).thenReturn(jedis);
        assertThat(cache.read(7, 50, 0)).isNull();
        cache.write(7, 50, 0, sample());
        assertThat(cache.stats().state()).isEqualTo("BYPASS");
        verify(pool, times(1)).getResource();
        clock.addAndGet(TimeUnit.SECONDS.toNanos(31));
        assertThat(cache.read(7, 50, 0)).isNull();
        assertThat(cache.stats()).isEqualTo(new RedisRankingCache.Stats("UP", 0, 1, 1));
    }

    @Test void malformedDataAndWriteFailuresDontEscape() {
        when(pool.getResource()).thenReturn(jedis);
        when(jedis.get(any(byte[].class))).thenReturn(new byte[]{0, 1});
        assertThat(cache.read(3, 10, 0)).isNull();
        clock.addAndGet(TimeUnit.SECONDS.toNanos(31));
        when(jedis.setex(any(byte[].class), anyLong(), any(byte[].class)))
                .thenThrow(new JedisConnectionException("offline"));
        cache.write(3, 10, 0, sample());
        assertThat(cache.stats().errors()).isEqualTo(2);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WHUT_REDIS_SMOKE", matches = "true")
    void realRedisWithDedicatedCredentials() {
        var live = new RedisRankingCache(mapper, true, System.getenv("WHUT_REDIS_PASSWORD"));
        try {
            assertThat(live.stats().state()).isEqualTo("UP");
            assertThat(live.read(0, 10, 0)).isNull();
            live.write(0, 10, 0, sample());
            assertThat(live.read(0, 10, 0)).usingRecursiveComparison().isEqualTo(sample());
            assertThat(live.stats().errors()).isZero();
        } finally {
            live.close();
        }
    }
}
