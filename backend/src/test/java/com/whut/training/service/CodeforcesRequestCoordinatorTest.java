package com.whut.training.service;

import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeforcesRequestCoordinatorTest {

    private static void awaitPending(CodeforcesRequestCoordinator coordinator, int count) throws InterruptedException {
        long start = System.nanoTime();
        while (coordinator.pendingRequests() < count && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(2)) {
            Thread.sleep(2);
        }
        assertThat(coordinator.pendingRequests()).isEqualTo(count);
    }

    @Test
    void checkInArrivingDuringCooldownCanStillOvertake() throws Exception {
        var coordinator = new CodeforcesRequestCoordinator(500);
        var callers = Executors.newSingleThreadExecutor();
        List<String> order = new CopyOnWriteArrayList<>();
        coordinator.start();
        try {
            coordinator.execute(CodeforcesRequestCoordinator.Priority.NORMAL, () -> order.add("first"));
            var sync = callers.submit(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.BACKGROUND, () -> order.add("sync")));
            awaitPending(coordinator, 1);
            coordinator.execute(CodeforcesRequestCoordinator.Priority.CHECK_IN, () -> order.add("check-in"));
            sync.get(3, TimeUnit.SECONDS);
            assertThat(order).containsExactly("first", "check-in", "sync");
        } finally {
            coordinator.shutdown();
            callers.shutdownNow();
        }
    }

    @Test
    void sustainedCheckInsLeaveASlotForTheOldestSync() throws Exception {
        var coordinator = new CodeforcesRequestCoordinator(0);
        var callers = Executors.newFixedThreadPool(6);
        List<Integer> order = new CopyOnWriteArrayList<>();
        try {
            for (int i = 0; i < 6; i++) {
                int index = i;
                var priority = i == 0 ? CodeforcesRequestCoordinator.Priority.BACKGROUND
                        : CodeforcesRequestCoordinator.Priority.CHECK_IN;
                callers.submit(() -> coordinator.execute(priority, () -> order.add(index)));
                awaitPending(coordinator, i + 1);
            }
            coordinator.start();
            callers.shutdown();
            assertThat(callers.awaitTermination(3, TimeUnit.SECONDS)).isTrue();
            assertThat(order).containsExactly(1, 2, 3, 4, 0, 5);
        } finally {
            coordinator.shutdown();
            callers.shutdownNow();
        }
    }

    @Test
    void timedOutQueuedWorkIsRemovedAndReleasesCapacity() throws Exception {
        CodeforcesRequestCoordinator coordinator = new CodeforcesRequestCoordinator(0, 1, 500);
        var meters = new SimpleMeterRegistry();
        coordinator.bindMetrics(meters);
        var executed = new java.util.concurrent.atomic.AtomicBoolean();
        try {
            // No worker yet: the request must expire in the queue, without executing its action.
            assertThatThrownBy(() -> coordinator.execute(CodeforcesRequestCoordinator.Priority.NORMAL, () -> {
                executed.set(true);
                return "expired";
            })).isInstanceOf(IOException.class).hasMessageContaining("timed out");
            assertThat(coordinator.pendingRequests()).isZero();
            assertThat(meters.get("training.cf.timeouts").counter().count()).isEqualTo(1);
            assertThat(meters.get("training.cf.wait").timer().count()).isZero();
            assertThat(meters.get("training.cf.execution").timer().count()).isZero();
            coordinator.start();
            assertThat(coordinator.execute(CodeforcesRequestCoordinator.Priority.CHECK_IN, () -> "next"))
                    .isEqualTo("next");
            assertThat(executed).isFalse();
            assertThat(meters.get("training.cf.wait").timer().count()).isEqualTo(1);
        } finally {
            coordinator.shutdown();
        }
    }

    @Test
    void rejectsNewWorkWhenTheBoundedQueueIsFull() throws Exception {
        CodeforcesRequestCoordinator coordinator = new CodeforcesRequestCoordinator(0, 1);
        coordinator.start();
        var callers = Executors.newSingleThreadExecutor();
        var firstStarted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        try {
            var first = callers.submit(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.NORMAL,
                    () -> {
                        firstStarted.countDown();
                        releaseFirst.await(2, TimeUnit.SECONDS);
                        return "done";
                    }
            ));
            assertTrue(firstStarted.await(1, TimeUnit.SECONDS));

            assertThatThrownBy(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.CHECK_IN,
                    () -> "rejected"
            )).isInstanceOf(IOException.class)
                    .hasMessageContaining("queue is full");

            releaseFirst.countDown();
            assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo("done");
        } finally {
            releaseFirst.countDown();
            callers.shutdownNow();
            coordinator.shutdown();
        }
    }

    @Test
    void checkInOvertakesQueuedBackgroundRequest() throws Exception {
        CodeforcesRequestCoordinator coordinator = new CodeforcesRequestCoordinator(0);
        coordinator.start();
        var callers = Executors.newFixedThreadPool(3);
        var firstStarted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        List<String> order = new CopyOnWriteArrayList<>();
        try {
            var first = callers.submit(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.NORMAL,
                    () -> {
                        order.add("first");
                        firstStarted.countDown();
                        releaseFirst.await(2, TimeUnit.SECONDS);
                        return "first";
                    }
            ));
            assertTrue(firstStarted.await(1, TimeUnit.SECONDS));

            var background = callers.submit(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.BACKGROUND,
                    () -> { order.add("background"); return "background"; }
            ));
            awaitPending(coordinator, 1);
            var checkIn = callers.submit(() -> coordinator.execute(
                    CodeforcesRequestCoordinator.Priority.CHECK_IN,
                    () -> { order.add("check-in"); return "check-in"; }
            ));
            awaitPending(coordinator, 2);

            releaseFirst.countDown();
            assertThat(first.get(2, TimeUnit.SECONDS)).isEqualTo("first");
            assertThat(checkIn.get(2, TimeUnit.SECONDS)).isEqualTo("check-in");
            assertThat(background.get(2, TimeUnit.SECONDS)).isEqualTo("background");
            assertThat(order).containsExactly("first", "check-in", "background");
        } finally {
            releaseFirst.countDown();
            callers.shutdownNow();
            coordinator.shutdown();
        }
    }
}
