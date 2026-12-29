package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import com.whut.training.repository.DailyCheckInJobRepository;
import com.whut.training.repository.UserRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DailyCheckInJobServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final User user = new User(7L, "owl", null, "password", UserRole.USER);
    private final DriverManagerDataSource source = new DriverManagerDataSource(
            "jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
    private final JdbcTemplate jdbc = new JdbcTemplate(source);
    private final DailyCheckInJobRepository store = new DailyCheckInJobRepository(jdbc, users);

    @BeforeEach void init() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V2__daily_check_in_jobs.sql")).execute(source);
        user.setCodeforcesHandle("owl");
        when(users.findById(7L)).thenReturn(java.util.Optional.of(user));
    }

    @Test void restartResumesWaitingAndInterruptedJobsOnceAndPreservesResults() {
        var daily = mock(DailySubmissionVerifier.class);
        var time = mock(TimeProvider.class);
        var date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        var before = new DailyCheckInJobService(daily, time, ignored -> {}, store);
        var first = before.submit(user, 1L);
        var second = before.submit(user, 2L);
        var interrupted = store.ready(Long.MAX_VALUE).get(0);
        assertThat(store.claim(interrupted, Long.MAX_VALUE)).isTrue();
        when(daily.verifyCheckIn(user, 1L, date)).thenReturn(() -> new CheckInResultResponse("MID", true, 1L, "OK", 1700));
        when(daily.verifyCheckIn(user, 2L, date)).thenReturn(() -> new CheckInResultResponse("MID", true, 2L, "OK", 1700));
        var after = new DailyCheckInJobService(daily, time, Runnable::run, store);
        after.resume();
        after.resume();
        assertThat(after.get(first.jobId(), 7L).result().score()).isEqualTo(1700);
        assertThat(after.submit(user, 2L).jobId()).isEqualTo(second.jobId());
        assertThat(store.claim(interrupted, Long.MAX_VALUE)).isFalse();
        verify(daily).verifyCheckIn(user, 1L, date);
        verify(daily).verifyCheckIn(user, 2L, date);
    }

    @Test void temporaryErrorsBackOffAndStopAfterThreeAttempts() {
        var daily = mock(DailySubmissionVerifier.class);
        var time = mock(TimeProvider.class);
        var date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        when(daily.verifyCheckIn(user, 123L, date)).thenThrow(new BusinessException(503, "temporary"));
        var service = new DailyCheckInJobService(daily, time, Runnable::run, store);
        var job = service.submit(user, 123L);
        assertThat(job.status()).isEqualTo("PENDING");
        assertThat(store.ready(System.currentTimeMillis())).isEmpty();
        for (int i = 0; i < 3; i++) {
            jdbc.update("UPDATE daily_check_in_job SET next_ms=0");
            service.dispatchReady();
        }
        assertThat(service.get(job.jobId(), 7L).errorCode()).isEqualTo(503);
        verify(daily, times(3)).verifyCheckIn(user, 123L, date);
    }

    @Test
    void positionsAdvanceAndQuotaIsPerUserIncludingMakeupsAfterDeduplication() {
        List<Runnable> tasks = new ArrayList<>();
        var daily = mock(DailySubmissionVerifier.class);
        var time = mock(TimeProvider.class);
        var date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        var service = new DailyCheckInJobService(daily, time, tasks::add, store);
        var other = new User(8L, "fox", null, "password", UserRole.USER);
        var first = service.submit(user, 100L);
        service.submitMakeup(user, new DailyMakeupRequest(date.minusDays(1), "1-A", 101L));
        var third = service.submit(user, 102L);
        assertThat(first.ahead()).isZero();
        assertThat(third.ahead()).isEqualTo(2);
        assertThat(service.submit(user, 100L).jobId()).isEqualTo(first.jobId());
        assertThatThrownBy(() -> service.submit(user, 103L))
                .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(429));
        assertThat(service.submit(other, 104L).ahead()).isEqualTo(3);
        when(daily.verifyCheckIn(user, 100L, date)).thenReturn(() -> {
            assertThat(service.get(first.jobId(), 7L).status()).isEqualTo("RUNNING");
            assertThat(service.stats()).isEqualTo(new DailyCheckInJobService.Stats(3, 1, 0, 0, 1, 1));
            return new CheckInResultResponse("EASY", true, 100L, "OK", 800);
        });
        tasks.get(0).run();
        assertThat(service.get(third.jobId(), 7L).ahead()).isEqualTo(1);
        assertThat(service.get(first.jobId(), 7L).ahead()).isNull();
        assertThat(service.submit(user, 103L).status()).isEqualTo("PENDING");
        assertThat(service.stats()).isEqualTo(new DailyCheckInJobService.Stats(4, 0, 1, 0, 1, 1));
    }

    @Test
    void fullExecutorDoesNotConsumeQuotaOrRetainPhantomJobs() {
        List<Runnable> tasks = new ArrayList<>();
        var time = mock(TimeProvider.class);
        when(time.today()).thenReturn(LocalDate.of(2026, 10, 15));
        var service = new DailyCheckInJobService(mock(DailySubmissionVerifier.class), time, task -> {
            if (tasks.isEmpty()) throw new RejectedExecutionException();
            tasks.add(task);
        }, store);
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> service.submit(user, 123L))
                    .isInstanceOfSatisfying(BusinessException.class, ex -> assertThat(ex.getCode()).isEqualTo(503));
        }
        assertThat(service.stats()).isEqualTo(new DailyCheckInJobService.Stats(0, 0, 0, 0, 0, 4));
        tasks.add(() -> {});
        assertThat(service.submit(user, 123L).ahead()).isZero();
    }

    @Test
    void failedSubmissionCanBeRetriedImmediately() {
        DailySubmissionVerifier daily = mock(DailySubmissionVerifier.class);
        TimeProvider time = mock(TimeProvider.class);
        LocalDate date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        when(daily.verifyCheckIn(user, 123L, date))
                .thenThrow(new BusinessException(400, "not accepted"))
                .thenReturn(() -> new CheckInResultResponse("HARD", true, 123L, "OK", 1900));
        DailyCheckInJobService service = new DailyCheckInJobService(daily, time, Runnable::run, store);

        var failed = service.submit(user, 123L);
        var retried = service.submit(user, 123L);

        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(retried.status()).isEqualTo("SUCCEEDED");
        assertThat(retried.jobId()).isNotEqualTo(failed.jobId());
        assertThat(service.stats()).isEqualTo(new DailyCheckInJobService.Stats(0, 0, 1, 1, 0, 0));
        verify(daily, times(2)).verifyCheckIn(user, 123L, date);
    }

    @Test
    void returnsImmediatelyAndDeduplicatesTheSameSubmission() {
        DailySubmissionVerifier dailyProblemService = mock(DailySubmissionVerifier.class);
        TimeProvider timeProvider = mock(TimeProvider.class);
        LocalDate submittedDate = LocalDate.of(2026, 8, 2);
        when(timeProvider.today()).thenReturn(submittedDate);
        List<Runnable> queued = new ArrayList<>();
        Executor executor = queued::add;
        DailyCheckInJobService service = new DailyCheckInJobService(dailyProblemService, timeProvider, executor, store);
        when(dailyProblemService.verifyCheckIn(user, 123L, submittedDate))
                .thenReturn(() -> new CheckInResultResponse("HARD", true, 123L, "OK", 1800));

        var pending = service.submit(user, 123L);
        var duplicate = service.submit(user, 123L);

        assertThat(pending.status()).isEqualTo("PENDING");
        assertThat(duplicate.jobId()).isEqualTo(pending.jobId());
        assertThat(queued).hasSize(1);
        queued.get(0).run();
        var finished = service.get(pending.jobId(), 7L);
        assertThat(finished.status()).isEqualTo("SUCCEEDED");
        assertThat(finished.result().score()).isEqualTo(1800);
        verify(dailyProblemService, times(1)).verifyCheckIn(user, 123L, submittedDate);
        assertThatThrownBy(() -> service.get(pending.jobId(), 8L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("forbidden");
    }
}
