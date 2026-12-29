package com.whut.training.service;

import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@Transactional
class TaskRunLogTest {
    @Autowired TaskRunLog runs;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test void excludesConcurrentTriggersAndMasksErrors() {
        var queue = new ArrayDeque<Runnable>();
        runs.submit("test", true, queue::add, () -> { throw new IllegalStateException("private-secret"); });
        runs.submit("test", false, queue::add, () -> TaskRunLog.Result.ok("duplicate"));
        assertThatThrownBy(() -> runs.submit("test", true, queue::add, () -> null)).isInstanceOf(BusinessException.class);
        assertThat(queue).hasSize(1);
        queue.remove().run();
        assertThat(runs.history("test").get(0).state()).isEqualTo("FAILED");
        assertThat(runs.history("test").toString()).doesNotContain("private-secret");
        assertThat(runs.running("test")).isFalse();
    }

    @Test void rejectsFullQueueAndRecoversUnfinishedRows() {
        assertThatThrownBy(() -> runs.submit("test", true,
                r -> { throw new RejectedExecutionException(); }, () -> null)).isInstanceOf(BusinessException.class);
        assertThat(runs.running("test")).isFalse();
        assertThat(runs.history("test").get(0).state()).isEqualTo("FAILED");
        runs.submit("test", false, Runnable::run, () -> TaskRunLog.Result.ok("done"));
        assertThat(runs.history("test").get(0).state()).isEqualTo("SUCCESS");
        new TaskRunLog(jdbc).submit("test", false, r -> {}, () -> null);
        runs.recover();
        assertThat(runs.history("test").get(0).state()).isEqualTo("INTERRUPTED");
    }
}
