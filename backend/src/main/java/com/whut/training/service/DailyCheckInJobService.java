package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyCheckInJobResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/** Asynchronous facade that prevents Codeforces rate-limit waiting from occupying HTTP request threads. */
@Service
public class DailyCheckInJobService {
    private static final Logger log = LoggerFactory.getLogger(DailyCheckInJobService.class);
    private static final long DEDUPLICATION_MILLIS = 10 * 60 * 1000L;
    private static final long RETENTION_MILLIS = 60 * 60 * 1000L;
    private static final int MAX_RETAINED_JOBS = 2000;
    private static final int MAX_ACTIVE_PER_USER = 3;

    private final DailyProblemService dailyProblemService;
    private final TimeProvider timeProvider;
    private final Executor executor;
    // Guard all indexes and transitions with the same lock, never the external check itself.
    private final Map<String, Job> jobs = new HashMap<>();
    private final Map<JobKey, String> jobIdsByRequest = new HashMap<>();
    private final Set<Job> active = new LinkedHashSet<>();
    private long succeeded, failed, reused, rejected;

    public record Stats(int pending, int running, long succeeded, long failed, long reused, long rejected) {}

    public synchronized Stats stats() {
        int running = (int) active.stream().filter(job -> "RUNNING".equals(job.status)).count();
        return new Stats(active.size() - running, running, succeeded, failed, reused, rejected);
    }

    public DailyCheckInJobService(
            DailyProblemService dailyProblemService,
            TimeProvider timeProvider,
            @Qualifier("dailyCheckInExecutor") Executor executor
    ) {
        this.dailyProblemService = dailyProblemService;
        this.timeProvider = timeProvider;
        this.executor = executor;
    }

    public DailyCheckInJobResponse submit(User user, Long submissionId) {
        return enqueue(user, submissionId, timeProvider.today(), null);
    }

    public DailyCheckInJobResponse submitMakeup(User user, DailyMakeupRequest request) {
        return enqueue(user, request.submissionId(), request.date(), request.problemKey());
    }

    private synchronized DailyCheckInJobResponse enqueue(User user, Long submissionId, LocalDate targetDate, String makeupKey) {
        long now = System.currentTimeMillis();
        JobKey key = new JobKey(user.getId(), submissionId, targetDate, makeupKey);
        String existingId = jobIdsByRequest.get(key);
        Job existing = existingId == null ? null : jobs.get(existingId);
        if (existing != null && (existing.isActive()
                || ("SUCCEEDED".equals(existing.status) && now - existing.createdAtMillis < DEDUPLICATION_MILLIS))) {
            reused++;
            return response(existing);
        }
        if (active.stream().filter(job -> job.key.userId.equals(key.userId)).count() >= MAX_ACTIVE_PER_USER) {
            rejected++;
            throw new BusinessException(429, "已有 3 个打卡或补交任务在处理中，请等其中一个完成后再提交");
        }

        if (jobs.size() >= MAX_RETAINED_JOBS) {
            cleanupExpiredJobs();
            if (jobs.size() >= MAX_RETAINED_JOBS) {
                rejected++;
                throw new BusinessException(503, "校验请求较多，请稍后重试");
            }
        }

        Job job = new Job(UUID.randomUUID().toString(), key, now);
        jobs.put(job.id, job);
        jobIdsByRequest.put(key, job.id);
        active.add(job);
        try {
            executor.execute(() -> run(job, user));
        } catch (RuntimeException ex) {
            active.remove(job);
            jobs.remove(job.id);
            jobIdsByRequest.remove(key, job.id);
            rejected++;
            if (ex instanceof RejectedExecutionException) {
                throw new BusinessException(503, "打卡校验队列暂时已满，请稍后重试");
            }
            throw ex;
        }
        return response(job);
    }

    public synchronized DailyCheckInJobResponse get(String jobId, Long requesterId) {
        Job job = jobs.get(jobId);
        if (job == null) throw new BusinessException(404, "打卡校验任务不存在或已过期");
        if (!job.key.userId.equals(requesterId)) throw new BusinessException(403, "forbidden");
        return response(job);
    }

    private DailyCheckInJobResponse response(Job job) {
        Integer ahead = null;
        String message = job.message;
        if ("PENDING".equals(job.status)) {
            int earlier = 0;
            for (Job other : active) {
                if (other == job) break;
                earlier++;
            }
            ahead = earlier;
            if (earlier > 0) message = "前方还有 " + earlier + " 个校验任务";
        }
        return new DailyCheckInJobResponse(job.id, job.status, message, ahead, job.errorCode, job.result);
    }

    private void run(Job job, User user) {
        synchronized (this) {
            job.running();
        }
        try {
            JobKey key = job.key;
            var result = key.makeupKey == null
                    ? dailyProblemService.checkIn(user, key.submissionId, key.targetDate)
                    : dailyProblemService.makeup(user, new DailyMakeupRequest(key.targetDate, key.makeupKey, key.submissionId));
            synchronized (this) {
                job.succeed(result);
                active.remove(job);
                succeeded++;
            }
        } catch (BusinessException ex) {
            fail(job, ex.getCode(), ex.getMessage());
        } catch (Exception ex) {
            log.error("Asynchronous daily check-in failed jobId={} userId={}", job.id, job.key.userId, ex);
            fail(job, 500, "打卡校验失败，请稍后重试");
        }
    }

    private synchronized void fail(Job job, int code, String message) {
        job.fail(code, message);
        active.remove(job);
        failed++;
    }

    @Scheduled(fixedDelayString = "${app.daily-check-in.cleanup-delay-ms:600000}")
    public synchronized void cleanupExpiredJobs() {
        long cutoff = System.currentTimeMillis() - RETENTION_MILLIS;
        jobs.entrySet().removeIf(entry -> {
            Job job = entry.getValue();
            if (job.isActive() || job.createdAtMillis >= cutoff) return false;
            jobIdsByRequest.remove(job.key, job.id);
            return true;
        });
    }

    private record JobKey(Long userId, Long submissionId, LocalDate targetDate, String makeupKey) {
    }

    private static final class Job {
        private final String id;
        private final JobKey key;
        private final long createdAtMillis;
        private String status = "PENDING";
        private String message = "校验任务已进入队列";
        private Integer errorCode;
        private CheckInResultResponse result;

        private Job(String id, JobKey key, long createdAtMillis) {
            this.id = id;
            this.key = key;
            this.createdAtMillis = createdAtMillis;
        }

        private void running() {
            status = "RUNNING";
            message = "正在核对 Codeforces 提交记录";
        }

        private boolean isActive() {
            return "PENDING".equals(status) || "RUNNING".equals(status);
        }

        private void succeed(CheckInResultResponse value) {
            result = value;
            message = "校验完成";
            status = "SUCCEEDED";
        }

        private void fail(int code, String value) {
            errorCode = code;
            message = value == null || value.isBlank() ? "校验失败" : value;
            status = "FAILED";
        }

    }
}
