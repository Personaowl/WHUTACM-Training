package com.whut.training.service;

import com.sun.management.OperatingSystemMXBean;
import com.whut.training.service.SystemMonitor.Memory;
import com.whut.training.service.SystemMonitor.Space;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Read only numeric counters. Never combine host /proc values with a different JVM memory limit. */
final class MemorySampler {
    private static final Set<String> MEMORY = Set.of("MemTotal", "MemAvailable", "Cached", "SwapTotal", "SwapFree");
    private static final Pattern COUNTER = Pattern.compile("^(\\w+):\\s+(\\d+)\\s+kB\\s*$");

    private MemorySampler() {}

    static Memory sample(OperatingSystemMXBean os) {
        boolean linux = "Linux".equalsIgnoreCase(os.getName());
        var info = linux ? read(Path.of("/proc/meminfo"), MEMORY) : Map.<String, Long>of();
        Long rss = linux ? read(Path.of("/proc/self/status"), Set.of("VmRSS")).get("VmRSS") : null;
        return calculate(os.getTotalMemorySize(), os.getFreeMemorySize(), info, rss);
    }

    static Memory calculate(long total, long free, Map<String, Long> info, Long rss) {
        if (total <= 0) return null;
        if (info.getOrDefault("MemTotal", -1L) != total) info = Map.of();
        Long available = valid(info.get("MemAvailable"), total);
        long remaining = available != null ? available : free;
        if (remaining < 0 || remaining > total) return null;
        Long swapTotal = info.get("SwapTotal");
        Long swapFree = swapTotal == null ? null : valid(info.get("SwapFree"), swapTotal);
        Space swap = swapFree == null ? null : new Space(swapTotal - swapFree, swapTotal);
        return new Memory(total - remaining, total, available, valid(info.get("Cached"), total), swap, rss);
    }

    private static Long valid(Long bytes, long total) {
        return bytes != null && bytes >= 0 && bytes <= total ? bytes : null;
    }

    static Map<String, Long> read(Path file, Set<String> fields) {
        var result = new HashMap<String, Long>();
        try (var reader = Files.newBufferedReader(file, StandardCharsets.ISO_8859_1)) {
            String line;
            while ((line = reader.readLine()) != null) {
                var match = COUNTER.matcher(line);
                if (!match.matches() || !fields.contains(match.group(1))) continue;
                try {
                    result.put(match.group(1), Math.multiplyExact(Long.parseLong(match.group(2)), 1024L));
                } catch (NumberFormatException | ArithmeticException ignored) {
                    // Skip overflow rather than displaying it as zero.
                }
                if (result.size() == fields.size()) break;
            }
        } catch (IOException | SecurityException ignored) {
            return Map.of();
        }
        return result;
    }
}
