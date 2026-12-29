package com.whut.training.service;

import com.whut.training.exception.BusinessException;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Supplier;

@Service
@DependsOnDatabaseInitialization
public class TaskRunLog {
    private static final Logger log = LoggerFactory.getLogger(TaskRunLog.class);
    private final JdbcTemplate jdbc;
    private final Set<String> active = ConcurrentHashMap.newKeySet();

    public record Run(String source, String state, long started, Long finished, String detail) {}
    public record Result(String state, String detail) {
        static Result ok(String detail) { return new Result("SUCCESS", detail); }
    }

    public TaskRunLog(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    // Single application instance: work from the previous process cannot still be executing.
    @PostConstruct
    void recover() {
        jdbc.update("UPDATE managed_task_run SET state='INTERRUPTED', finished_ms=?, detail='服务已重启' WHERE state='RUNNING'",
                System.currentTimeMillis());
    }

    List<Run> history(String key) {
        return jdbc.query("""
                SELECT * FROM managed_task_run WHERE task_key=? ORDER BY started_ms DESC, id DESC LIMIT 10
                """, (rs, n) -> new Run(rs.getString("source_type"), rs.getString("state"), rs.getLong("started_ms"),
                rs.getObject("finished_ms", Long.class), rs.getString("detail")), key);
    }

    boolean running(String key) { return active.contains(key); }

    void submit(String key, boolean manual, Executor executor, Supplier<Result> operation) {
        if (!active.add(key)) {
            if (manual) throw new BusinessException(409, "该任务已在执行");
            return;
        }
        long now = System.currentTimeMillis();
        try {
            jdbc.update("DELETE FROM managed_task_run WHERE task_key=? AND started_ms<?", key, now - Duration.ofDays(90).toMillis());
            jdbc.update("""
                    INSERT INTO managed_task_run(task_key, source_type, state, started_ms, detail)
                    VALUES(?, ?, 'RUNNING', ?, '已受理，等待执行结果')
                    """, key, manual ? "MANUAL" : "AUTO", now);
        } catch (RuntimeException e) {
            active.remove(key);
            throw e;
        }
        try {
            executor.execute(() -> {
                Result result;
                try {
                    result = operation.get();
                } catch (RuntimeException e) {
                    log.warn("Managed task {} failed: {}", key, e.getClass().getSimpleName());
                    String reason = e instanceof DataAccessException ? "数据库操作失败" :
                            e instanceof BusinessException be ? "业务校验或外部请求失败：" + be.getCode() : "执行异常，请检查服务日志";
                    result = new Result("FAILED", reason);
                }
                finish(key, now, result);
            });
        } catch (RejectedExecutionException rejected) {
            finish(key, now, new Result("FAILED", "执行队列已满"));
            throw new BusinessException(503, "执行队列繁忙，请稍后再试");
        }
    }

    private void finish(String key, long started, Result result) {
        try {
            jdbc.update("""
                    UPDATE managed_task_run SET state=?, detail=?, finished_ms=?
                    WHERE task_key=? AND started_ms=? AND state='RUNNING'
                    """, result.state(), result.detail(), System.currentTimeMillis(), key, started);
        } finally {
            active.remove(key);
        }
    }
}
