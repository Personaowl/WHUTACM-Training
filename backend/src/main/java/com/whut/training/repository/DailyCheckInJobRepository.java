package com.whut.training.repository;

import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyCheckInJobResponse;
import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

@Repository
public class DailyCheckInJobRepository {
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public DailyCheckInJobRepository(JdbcTemplate jdbc, UserRepository users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    public record Job(String id, Long userId, String handle, Long submissionId, LocalDate date,
                      String makeupKey, int attempts) {}

    private Job job(ResultSet rs, int index) throws SQLException {
        return new Job(rs.getString("job_id"), rs.getLong("user_id"), rs.getString("cf_handle"),
                rs.getLong("submission_id"), rs.getDate("target_date").toLocalDate(),
                rs.getString("makeup_key"), rs.getInt("attempts"));
    }

    public void insert(Job job, long now) {
        jdbc.update("""
                INSERT INTO daily_check_in_job
                (job_id,user_id,cf_handle,submission_id,target_date,makeup_key,status,created_ms,next_ms)
                VALUES (?,?,?,?,?,?,'PENDING',?,?)
                """, job.id(), job.userId(), job.handle(), job.submissionId(), job.date(), job.makeupKey(), now, now);
    }

    public Optional<String> existing(Job job, long cutoff) {
        return jdbc.queryForList("""
                SELECT job_id FROM daily_check_in_job
                WHERE user_id=? AND submission_id=? AND target_date=?
                  AND (makeup_key=? OR (makeup_key IS NULL AND ? IS NULL))
                  AND (cf_handle=? OR (cf_handle IS NULL AND ? IS NULL))
                  AND (status IN ('PENDING','RUNNING') OR (status='SUCCEEDED' AND created_ms>=?))
                ORDER BY seq DESC LIMIT 1
                """, String.class, job.userId(), job.submissionId(), job.date(), job.makeupKey(), job.makeupKey(),
                job.handle(), job.handle(), cutoff).stream().findFirst();
    }

    public DailyCheckInJobResponse get(String id, Long owner) {
        return jdbc.query("""
                SELECT j.*, (SELECT COUNT(*) FROM daily_check_in_job a
                    WHERE a.status='RUNNING' OR (a.status='PENDING' AND
                    (a.next_ms<j.next_ms OR (a.next_ms=j.next_ms AND a.seq<j.seq)))) AS ahead
                FROM daily_check_in_job j WHERE j.job_id=?
                """, (rs, i) -> {
            if (rs.getLong("user_id") != owner) throw new BusinessException(403, "forbidden");
            String status = rs.getString("status");
            Integer ahead = "PENDING".equals(status) ? rs.getInt("ahead") : null;
            String message = switch (status) {
                case "RUNNING" -> "正在核对 Codeforces 提交记录";
                case "PENDING" -> rs.getInt("attempts") > 0 ? "上次校验中断或暂不可用，等待自动重试"
                        : ahead > 0 ? "前方还有 " + ahead + " 个校验任务" : "校验任务已进入队列";
                case "SUCCEEDED" -> "校验完成";
                default -> rs.getString("message");
            };
            var result = "SUCCEEDED".equals(status) ? new CheckInResultResponse(rs.getString("result_type"),
                    rs.getBoolean("accepted"), rs.getLong("submission_id"), rs.getString("verdict"),
                    rs.getObject("score", Integer.class)) : null;
            return new DailyCheckInJobResponse(rs.getString("job_id"), status, message, ahead,
                    rs.getObject("error_code", Integer.class), result);
        }, id).stream().findFirst().orElseThrow(() -> new BusinessException(404, "打卡校验任务不存在或已过期"));
    }

    public int activeFor(Long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM daily_check_in_job WHERE user_id=? AND finished_ms IS NULL",
                Integer.class, userId);
    }

    public int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM daily_check_in_job", Integer.class);
    }

    public record QueueSize(int pending, int running) {}

    public QueueSize queueSize() {
        return jdbc.queryForObject("""
                SELECT COUNT(CASE WHEN status='PENDING' THEN 1 END), COUNT(CASE WHEN status='RUNNING' THEN 1 END)
                FROM daily_check_in_job WHERE finished_ms IS NULL
                """, (rs, n) -> new QueueSize(rs.getInt(1), rs.getInt(2)));
    }

    public List<Job> ready(long now) {
        return jdbc.query("""
                SELECT * FROM daily_check_in_job WHERE status='PENDING' AND next_ms<=?
                ORDER BY next_ms,seq LIMIT 102
                """, this::job, now);
    }

    public void discardRejected(String id) {
        jdbc.update("DELETE FROM daily_check_in_job WHERE job_id=? AND status='PENDING' AND attempts=0", id);
    }

    public boolean claim(Job job, long leaseUntil) {
        return jdbc.update("""
                UPDATE daily_check_in_job SET status='RUNNING',attempts=attempts+1,next_ms=?
                WHERE job_id=? AND status='PENDING' AND attempts=?
                """, leaseUntil, job.id(), job.attempts()) == 1;
    }

    public User currentUser(Job job) {
        return users.findById(job.userId())
                .filter(u -> java.util.Objects.equals(u.getCodeforcesHandle(), job.handle()))
                .orElseThrow(() -> new BusinessException(403, "账号或 CF 绑定已变更，请重新提交"));
    }

    @Transactional
    public void complete(Job job, Supplier<CheckInResultResponse> record) {
        users.lockForCheckIn(job.userId());
        currentUser(job);
        var result = record.get();
        int updated = jdbc.update("""
                UPDATE daily_check_in_job SET status='SUCCEEDED',finished_ms=?,result_type=?,accepted=?,verdict=?,score=?
                WHERE job_id=? AND status='RUNNING' AND attempts=?
                """, System.currentTimeMillis(), result.type(), result.accepted(), result.verdict(), result.score(),
                job.id(), job.attempts() + 1);
        if (updated != 1) throw new IllegalStateException("Check-in attempt superseded");
    }

    public boolean fail(Job job, int code, String message) {
        return jdbc.update("""
                UPDATE daily_check_in_job SET status='FAILED',finished_ms=?,error_code=?,message=?
                WHERE job_id=? AND status='RUNNING' AND attempts=?
                """, System.currentTimeMillis(), code, message, job.id(), job.attempts() + 1) == 1;
    }

    public void retry(Job job, long next) {
        jdbc.update("""
                UPDATE daily_check_in_job SET status='PENDING',next_ms=?
                WHERE job_id=? AND status='RUNNING' AND attempts=?
                """, next, job.id(), job.attempts() + 1);
    }

    /** One service instance owns this queue. A crash may leave interrupted work marked RUNNING. */
    public int recover(long now, boolean startup, int maxAttempts) {
        int expired = jdbc.update("""
                UPDATE daily_check_in_job SET status='FAILED',finished_ms=?,error_code=503,message='校验中断，请重新提交'
                WHERE status='RUNNING' AND next_ms<=? AND attempts>=?
                """, now, startup ? Long.MAX_VALUE : now, maxAttempts);
        jdbc.update("""
                UPDATE daily_check_in_job SET status='PENDING',next_ms=?
                WHERE status='RUNNING' AND next_ms<=? AND attempts<?
                """, now, startup ? Long.MAX_VALUE : now, maxAttempts);
        return expired;
    }

    public void cleanup(long cutoff) {
        jdbc.update("DELETE FROM daily_check_in_job WHERE finished_ms<?", cutoff);
    }
}
