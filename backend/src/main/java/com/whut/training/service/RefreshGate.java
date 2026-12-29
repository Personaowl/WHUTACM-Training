package com.whut.training.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/** Each data source has its own worker pool and cooldown, keyed by the binding it read. */
final class RefreshGate<K> {
    record Account(long userId, String platform, String account) {}

    private final Set<K> active = ConcurrentHashMap.newKeySet();
    private final Cache<K, Long> retryAt;
    private final Executor executor;
    private final String source;
    private final long failureDelay, rejectionDelay;

    RefreshGate(String source, Executor executor, int failureSeconds, int rejectionSeconds) {
        this.source = source;
        this.executor = executor;
        failureDelay = TimeUnit.SECONDS.toNanos(failureSeconds);
        rejectionDelay = TimeUnit.SECONDS.toNanos(rejectionSeconds);
        retryAt = Caffeine.newBuilder().maximumSize(4096)
                .expireAfterWrite(Math.max(failureDelay, rejectionDelay), TimeUnit.NANOSECONDS).build();
    }

    boolean running(K key) { return active.contains(key); }

    boolean deferred(K key) {
        Long deadline = retryAt.getIfPresent(key);
        return deadline != null && deadline - System.nanoTime() > 0;
    }

    void submit(K key, Runnable task) {
        if (!active.add(key)) return;
        if (deferred(key)) {
            active.remove(key);
            return;
        }
        try {
            executor.execute(() -> {
                try {
                    task.run();
                    retryAt.invalidate(key);
                } catch (RuntimeException ex) {
                    retryAt.put(key, System.nanoTime() + failureDelay);
                    LoggerFactory.getLogger(RefreshGate.class).warn("{} refresh failed: {}", source, ex.getClass().getSimpleName());
                } finally {
                    active.remove(key);
                }
            });
        } catch (RejectedExecutionException ex) {
            retryAt.put(key, System.nanoTime() + rejectionDelay);
            active.remove(key);
        }
    }
}
