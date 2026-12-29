package com.whut.training.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

class RefreshGateTest {
    @Test void failureAndDeduplicationAreScopedToOneBinding() {
        var queue = new ArrayDeque<Runnable>();
        var gate = new RefreshGate<RefreshGate.Account>("test", queue::add, 300, 30);
        var oldKey = new RefreshGate.Account(1L, "luogu", "before");
        var newKey = new RefreshGate.Account(1L, "luogu", "after");
        gate.submit(oldKey, () -> { throw new IllegalStateException("private"); });
        gate.submit(oldKey, () -> fail("duplicate"));
        assertThat(queue).hasSize(1);
        queue.remove().run();
        assertThat(gate.running(oldKey)).isFalse();
        assertThat(gate.deferred(oldKey)).isTrue();
        gate.submit(oldKey, () -> fail("cooldown"));
        gate.submit(newKey, () -> {});
        assertThat(queue).hasSize(1);
        queue.remove().run();
        assertThat(gate.deferred(newKey)).isFalse();
    }

    @Test void rejectionReleasesTheGateAndBacksOff() {
        var gate = new RefreshGate<Long>("test", task -> { throw new RejectedExecutionException(); }, 60, 30);
        gate.submit(1L, () -> fail("rejected"));
        assertThat(gate.running(1L)).isFalse();
        assertThat(gate.deferred(1L)).isTrue();
    }
}
