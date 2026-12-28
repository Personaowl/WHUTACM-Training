package com.whut.training.service;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** Isolate schedule reads only. A broken calendar must never block check-in verification. */
@Component
public class ScheduleGuard {
    private static final List<String> SOURCES = List.of("CODEFORCES", "ATCODER", "NOWCODER", "LUOGU");
    private final Map<String, CircuitBreaker> breakers;

    public ScheduleGuard() {
        var config = CircuitBreakerConfig.custom().slidingWindowSize(5).minimumNumberOfCalls(3)
                .failureRateThreshold(60).waitDurationInOpenState(Duration.ofMinutes(2))
                .permittedNumberOfCallsInHalfOpenState(1).build();
        breakers = SOURCES.stream().collect(Collectors.toUnmodifiableMap(
                name -> name, name -> CircuitBreaker.of(name, config)));
    }

    <T> T fetch(String source, Supplier<T> request) {
        return breakers.get(source).executeSupplier(request);
    }

    public record Source(String platform, String state, int calls, int failures) {}

    public List<Source> snapshot() {
        return SOURCES.stream().map(name -> {
            var breaker = breakers.get(name);
            var window = breaker.getMetrics();
            return new Source(name, breaker.getState().name(), window.getNumberOfBufferedCalls(),
                    window.getNumberOfFailedCalls());
        }).toList();
    }
}
