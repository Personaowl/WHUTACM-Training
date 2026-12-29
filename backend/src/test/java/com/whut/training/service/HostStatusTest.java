package com.whut.training.service;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class HostStatusTest {
    @Test void fixedFieldsOnlyAndFailuresAreIndependent() {
        String sha = "abcd1234".repeat(5);
        var sample = HostStatus.parse(List.of("100", "version " + sha, "queue 4 2 0", "mysql\t123\t0.98",
                "release 2026-12-28T00:00:00Z result=rolled-back scope=backend to=" + sha + " seconds=111",
                "/whut-acm-backend running healthy", "whut-acm-backend 1.20% 411MiB / 1.75GiB",
                "/private running healthy", "whut-cache-redis-1 12% secret / 1MiB",
                "MemTotal: 1024", "MemAvailable: 512"), Instant.ofEpochSecond(110));
        assertThat(sample.stale()).isFalse();
        assertThat(sample.queue().consumers()).isZero();
        assertThat(sample.mysql().meanMs()).isEqualTo(.98);
        assertThat(sample.release().result()).isEqualTo("rolled-back");
        assertThat(sample.version()).isEqualTo("abcd1234");
        assertThat(sample.containers().get(0).cpu()).isEqualTo(1.2);
        assertThat(sample.availableBytes()).isEqualTo(524288);
        assertThat(sample.toString()).doesNotContain("private", "secret");
        var old = HostStatus.parse(List.of("100", "mysql NULL NULL"), Instant.ofEpochSecond(300));
        assertThat(old.stale()).isTrue();
        assertThat(old.queue()).isNull();
        assertThat(old.mysql()).isNull();
    }
}
