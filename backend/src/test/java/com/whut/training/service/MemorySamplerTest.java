package com.whut.training.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class MemorySamplerTest {
    @Test void usesAvailableNotFreeAndSeparatesProcessMemory(@TempDir Path dir) throws IOException {
        var file = dir.resolve("fixture");
        Files.writeString(file, """
                MemTotal:     4009852 kB
                MemFree:       656544 kB
                MemAvailable: 1930744 kB
                Cached:       1286672 kB
                SwapTotal:    1486844 kB
                SwapFree:     1486844 kB
                VmRSS:         321456 kB
                """);
        var info = MemorySampler.read(file, Set.of("MemTotal", "MemAvailable", "Cached", "SwapTotal", "SwapFree"));
        var status = MemorySampler.read(file, Set.of("VmRSS"));
        assertThat(status).containsOnlyKeys("VmRSS");
        var m = MemorySampler.calculate(4009852L * 1024, 656544L * 1024, info, status.get("VmRSS"));
        assertThat(m.used()).isEqualTo(2079108L * 1024);
        assertThat(m.available()).isEqualTo(1930744L * 1024);
        assertThat(m.cached()).isEqualTo(1286672L * 1024);
        assertThat(m.processRss()).isEqualTo(321456L * 1024);
        assertThat(m.swap()).isEqualTo(new SystemMonitor.Space(0, 1486844L * 1024));
    }

    @Test void limitsAndUnavailableDataNeverMixScopes(@TempDir Path dir) throws IOException {
        var host = Map.of("MemTotal", 8192L, "MemAvailable", 1024L, "Cached", 256L,
                "SwapTotal", 2048L, "SwapFree", 1024L);
        assertThat(MemorySampler.calculate(2048, 256, host, 200L))
                .isEqualTo(new SystemMonitor.Memory(1792, 2048, null, null, null, 200L));
        var file = dir.resolve("missing");
        assertThat(MemorySampler.read(file, Set.of("Cached"))).isEmpty();
        Files.writeString(file, "Cached: 999999999999999999 kB\nVmRSS: 10 MB\nMemAvailable: -1 kB\n");
        assertThat(MemorySampler.read(file, Set.of("Cached", "VmRSS", "MemAvailable"))).isEmpty();
        assertThat(MemorySampler.calculate(42, 44, Map.of(), null)).isNull();
        assertThat(MemorySampler.calculate(42, 10, Map.of("MemTotal", 42L, "MemAvailable", 43L), null))
                .isEqualTo(new SystemMonitor.Memory(32, 42, null, null, null, null));
    }

    @Test void distinguishesDisabledSwapFromMissingOrInconsistentCounters() {
        for (long free : new long[]{0, 7, 10, 11}) {
            var info = Map.of("MemTotal", 100L, "MemAvailable", 0L, "SwapTotal", 10L, "SwapFree", free);
            var memory = MemorySampler.calculate(100, 5, info, null);
            assertThat(memory.used()).isEqualTo(100);
            assertThat(memory.swap()).isEqualTo(free > 10 ? null : new SystemMonitor.Space(10 - free, 10));
        }
        assertThat(MemorySampler.calculate(100, 5, Map.of("MemTotal", 100L, "SwapTotal", 0L, "SwapFree", 0L), null)
                .swap()).isEqualTo(new SystemMonitor.Space(0, 0));
    }
}
