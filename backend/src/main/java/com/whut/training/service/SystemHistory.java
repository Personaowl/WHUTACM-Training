package com.whut.training.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.whut.training.exception.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** A bounded, fixed set of aggregates. Neither PromQL nor the upstream address comes from HTTP input. */
@Service
public class SystemHistory {
    private static final Map<String, String> QUERIES = Map.of(
            "cpu", "100 * (1 - avg(rate(node_cpu_seconds_total{job=\"host\",mode=\"idle\"}[STEP])))",
            "memory", "100 * (1 - avg_over_time(node_memory_MemAvailable_bytes{job=\"host\"}[STEP])"
                    + " / avg_over_time(node_memory_MemTotal_bytes{job=\"host\"}[STEP]))",
            "load", "avg_over_time(node_load1{job=\"host\"}[STEP])",
            "latency", "1000 * avg_over_time(probe_duration_seconds{job=\"training\"}[STEP])",
            "probes", "count_over_time(probe_success{job=\"training\"}[STEP])",
            "passed", "sum_over_time(probe_success{job=\"training\"}[STEP])"
    );

    private final ObjectMapper mapper;
    private final int port;
    private final HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofMillis(500)).build();
    private final Cache<String, Series> cache = Caffeine.newBuilder().maximumSize(3)
            .expireAfterWrite(Duration.ofSeconds(45)).build();

    @Autowired
    public SystemHistory(ObjectMapper mapper, @Value("${app.monitoring.history-enabled:false}") boolean enabled) {
        this(mapper, enabled ? 19090 : 0);
    }

    SystemHistory(ObjectMapper mapper, int port) {
        this.mapper = mapper;
        this.port = port;
    }

    public record Series(long end, int step, Map<String, Double[]> values) {}

    private record Window(int step, int count) {}

    public Series read(String range) {
        Window window = switch (range) {
            case "1h" -> new Window(120, 30);
            case "24h" -> new Window(300, 288);
            case "7d" -> new Window(1800, 336);
            default -> throw new BusinessException(400, "仅支持 1h、24h 和 7d");
        };
        if (port == 0) throw new BusinessException(503, "历史监控未启用");
        return cache.get(range, ignored -> fetch(window.step(), window.count()));
    }

    private Series fetch(int step, int count) {
        long end = Instant.now().getEpochSecond();
        long start = end - (long) (count - 1) * step;
        String query = QUERIES.entrySet().stream()
                .map(entry -> "label_replace((" + entry.getValue().replace("STEP", step + "s")
                        + "),\"series\",\"" + entry.getKey() + "\",\"\",\"\")")
                .collect(Collectors.joining(" or "));
        String form = "query=" + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&start=" + start + "&end=" + end + "&step=" + step + "&timeout=2s";
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/query_range"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(3)).POST(HttpRequest.BodyPublishers.ofString(form)).build();
        var pending = client.sendAsync(request, ignored -> new PublicProfileVerifier.LimitedBody(256 * 1024));
        try {
            var response = pending.get(3, TimeUnit.SECONDS);
            if (response.statusCode() == 200) return parse(response.body(), end, step, count);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) {
            // Do not forward Prometheus errors or metadata to the browser.
        } finally {
            pending.cancel(true);
        }
        throw new BusinessException(503, "历史监控暂时不可用");
    }

    private Series parse(String body, long end, int step, int count) throws IOException {
        JsonNode root = mapper.readTree(body);
        JsonNode data = root.path("data");
        if (!"success".equals(root.path("status").asText()) || !"matrix".equals(data.path("resultType").asText())
                || !data.path("result").isArray()) throw new IOException("Invalid history response");

        // Preserve missing buckets as null: a failed probe is an observed zero, not a gap.
        Map<String, Double[]> values = new LinkedHashMap<>();
        QUERIES.keySet().forEach(key -> values.put(key, new Double[count]));
        for (var row : data.path("result")) {
            Double[] series = values.get(row.path("metric").path("series").asText());
            if (series == null) continue;
            for (var sample : row.path("values")) {
                long timestamp = sample.path(0).asLong(-1);
                long age = end - timestamp;
                double value = sample.path(1).asDouble(Double.NaN);
                if (timestamp > 0 && age >= 0 && age % step == 0 && age / step < count && Double.isFinite(value)) {
                    series[count - 1 - (int) (age / step)] = value;
                }
            }
        }
        return new Series(end, step, values);
    }
}
