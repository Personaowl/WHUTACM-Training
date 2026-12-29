package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.DailyCheckInJobResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyCheckInJobRepository;
import com.whut.training.repository.DailyCheckInJobRepository.Job;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.LongAdder;

/** MySQL owns the jobs; the bounded local executor only holds dispatches for this instance. */
@Service
public class DailyCheckInJobService {
    private static final Logger log = LoggerFactory.getLogger(DailyCheckInJobService.class);
    private static final long DEDUPLICATION_MILLIS = 10 * 60 * 1000L;
    private static final long RETENTION_MILLIS = 60 * 60 * 1000L;
    private static final int MAX_RETAINED_JOBS = 2000;
    private static final int MAX_ATTEMPTS = 3;

    private final DailySubmissionVerifier verifier;
    private final TimeProvider time;
    private final Executor executor;
    private final DailyCheckInJobRepository jobs;
    private final Set<String> dispatched = ConcurrentHashMap.newKeySet();
    private final LongAdder succeeded = new LongAdder(), failed = new LongAdder();
    private final LongAdder reused = new LongAdder(), rejected = new LongAdder();

    public DailyCheckInJobService(DailySubmissionVerifier verifier, TimeProvider time,
            @Qualifier("dailyCheckInExecutor") Executor executor, DailyCheckInJobRepository jobs) {
        this.verifier = verifier;
        this.time = time;
        this.executor = executor;
        this.jobs = jobs;
    }

    public record Stats(int pending, int running, long succeeded, long failed, long reused, long rejected) {}

    public Stats stats() {
        var queue = jobs.queueSize();
        return new Stats(queue.pending(), queue.running(), succeeded.sum(), failed.sum(),
                reused.sum(), rejected.sum());
    }

    public DailyCheckInJobResponse submit(User user, Long submissionId) {
        return enqueue(user, submissionId, time.today(), null);
    }

    public DailyCheckInJobResponse submitMakeup(User user, DailyMakeupRequest request) {
        return enqueue(user, request.submissionId(), request.date(), request.problemKey());
    }

    private synchronized DailyCheckInJobResponse enqueue(User user, Long submissionId, LocalDate date, String key) {
        long now = System.currentTimeMillis();
        var job = new Job(UUID.randomUUID().toString(), user.getId(), user.getCodeforcesHandle(), submissionId,
                date, key, 0);
        var existing = jobs.existing(job, now - DEDUPLICATION_MILLIS);
        if (existing.isPresent()) {
            reused.increment();
            return get(existing.get(), user.getId());
        }
        if (jobs.activeFor(user.getId()) >= 3) {
            rejected.increment();
            throw new BusinessException(429, "已有 3 个打卡或补交任务在处理中，请等其中一个完成后再提交");
        }
        if (jobs.count() >= MAX_RETAINED_JOBS) {
            cleanupExpiredJobs();
            if (jobs.count() >= MAX_RETAINED_JOBS) {
                rejected.increment();
                throw new BusinessException(503, "校验请求较多，请稍后重试");
            }
        }
        jobs.insert(job, now);
        if (!dispatch(job)) {
            jobs.discardRejected(job.id());
            rejected.increment();
            throw new BusinessException(503, "打卡校验队列暂时已满，请稍后重试");
        }
        return get(job.id(), user.getId());
    }

    public DailyCheckInJobResponse get(String jobId, Long requesterId) {
        return jobs.get(jobId, requesterId);
    }

    private boolean dispatch(Job job) {
        if (!dispatched.add(job.id())) return true;
        try {
            executor.execute(() -> {
                try {
                    run(job);
                } finally {
                    dispatched.remove(job.id());
                }
            });
            return true;
        } catch (RejectedExecutionException ex) {
            dispatched.remove(job.id());
            return false;
        }
    }

    private void run(Job job) {
        if (!jobs.claim(job, System.currentTimeMillis() + 120_000)) return;
        try {
            var user = jobs.currentUser(job);
            var record = job.makeupKey() == null
                    ? verifier.verifyCheckIn(user, job.submissionId(), job.date())
                    : verifier.verifyMakeup(user, new DailyMakeupRequest(job.date(), job.makeupKey(), job.submissionId()));
            jobs.complete(job, record);
            succeeded.increment();
        } catch (BusinessException ex) {
            if (ex.getCode() == 503 && job.attempts() + 1 < MAX_ATTEMPTS) {
                jobs.retry(job, System.currentTimeMillis() + (job.attempts() == 0 ? 5_000 : 15_000));
            } else {
                fail(job, ex.getCode(), ex.getMessage());
            }
        } catch (Exception ex) {
            log.error("Asynchronous daily check-in failed jobId={}", job.id(), ex);
            fail(job, 500, "打卡校验失败，请稍后重试");
        }
    }

    private void fail(Job job, int code, String message) {
        String safe = message == null || message.isBlank() ? "校验失败" : message;
        if (jobs.fail(job, code, safe.substring(0, Math.min(safe.length(), 512)))) failed.increment();
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void resume() {
        cleanupExpiredJobs();
        failed.add(jobs.recover(System.currentTimeMillis(), true, MAX_ATTEMPTS));
        dispatchReady();
    }

    @Scheduled(initialDelay = 5000, fixedDelay = 5000)
    public synchronized void dispatchReady() {
        long now = System.currentTimeMillis();
        failed.add(jobs.recover(now, false, MAX_ATTEMPTS));
        for (Job job : jobs.ready(now)) {
            if (!dispatch(job)) break;
        }
    }

    @Scheduled(fixedDelayString = "${app.daily-check-in.cleanup-delay-ms:600000}")
    public void cleanupExpiredJobs() {
        jobs.cleanup(System.currentTimeMillis() - RETENTION_MILLIS);
    }
}
