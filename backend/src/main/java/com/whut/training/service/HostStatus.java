package com.whut.training.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/** Parse only fixed metric fields from the host timer's read-only snapshot. */
public record HostStatus(Instant sampledAt, boolean stale, Long totalBytes, Long availableBytes,
                         List<Container> containers, Queue queue, Sql mysql, String version, Release release) {
    private static final List<String> NAMES = List.of("whut-acm-backend", "whut-cache-redis-1",
            "whut-messaging-rabbit-1", "whut-monitoring-prometheus-1", "whut-monitoring-grafana-1",
            "whut-monitoring-node-1", "whut-monitoring-probe-1");
    public record Container(String name, String state, Double cpu, String memory, String limit) {}
    public record Queue(long ready, long unacked, long consumers) {}
    public record Sql(long statements, double meanMs) {}
    public record Release(Instant at, String result, String scope, String target, long seconds) {}

    static HostStatus read() {
        Path file = Path.of("/run/whut-status/snapshot");
        try {
            if (!Files.isRegularFile(file) || Files.size(file) > 16384) return null;
            return parse(Files.readAllLines(file), Instant.now());
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    static HostStatus parse(List<String> lines, Instant now) {
        if (lines.isEmpty()) return null;
        Instant at = Instant.ofEpochSecond(Long.parseLong(lines.get(0)));
        boolean stale = at.isBefore(now.minusSeconds(150)) || at.isAfter(now.plusSeconds(30));
        var states = new HashMap<String, String>();
        var usage = new HashMap<String, String[]>();
        Queue queue = null;
        Sql sql = null;
        Release release = null;
        Long total = null, available = null;
        String version = null;
        for (String line : lines) {
            String[] p = line.split("\\s+");
            try {
                if (line.matches("queue [0-9]+ [0-9]+ [0-9]+"))
                    queue = new Queue(Long.parseLong(p[1]), Long.parseLong(p[2]), Long.parseLong(p[3]));
                if (line.matches("mysql\\s+[0-9]+\\s+[0-9]+([.][0-9]+)?"))
                    sql = new Sql(Long.parseLong(p[1]), Double.parseDouble(p[2]));
                if (line.matches("MemTotal: [0-9]+")) total = Long.parseLong(p[1]) * 1024;
                if (line.matches("MemAvailable: [0-9]+")) available = Long.parseLong(p[1]) * 1024;
                if (line.matches("version [a-f0-9]{40}")) version = p[1].substring(0, 8);
                if (line.matches("release \\S+ result=(success|failed|rolled-back|rollback-failed|baseline) "
                        + "scope=(backend|frontend|full|none|unknown) to=([a-f0-9]{40}|unknown) seconds=[0-9]+"))
                    release = new Release(Instant.parse(p[1]), p[2].substring(7), p[3].substring(6),
                            p[4].substring(3, Math.min(11, p[4].length())), Long.parseLong(p[5].substring(8)));
                if (p.length == 3 && p[0].startsWith("/") && NAMES.contains(p[0].substring(1))) {
                    String status = switch (p[1]) {
                        case "running" -> switch (p[2]) {
                            case "healthy", "unhealthy", "starting" -> p[2];
                            default -> "running";
                        };
                        case "exited", "dead", "paused", "restarting", "created" -> p[1];
                        default -> "unknown";
                    };
                    states.put(p[0].substring(1), status);
                }
                if (p.length == 5 && NAMES.contains(p[0]) && p[1].matches("[0-9]+([.][0-9]+)?%")
                        && p[2].matches("[0-9.]+[KMGT]?i?B") && p[4].matches("[0-9.]+[KMGT]?i?B"))
                    usage.put(p[0], p);
            } catch (NumberFormatException | java.time.DateTimeException ignored) {
                // A failed source must not hide the rest of the sample.
            }
        }
        var containers = NAMES.stream().map(name -> {
            var row = usage.get(name);
            return new Container(name, states.getOrDefault(name, "unknown"),
                    row == null ? null : Double.valueOf(row[1].replace("%", "")),
                    row == null ? null : row[2], row == null ? null : row[4]);
        }).toList();
        return new HostStatus(at, stale, total, available, containers, queue, sql, version, release);
    }
}
