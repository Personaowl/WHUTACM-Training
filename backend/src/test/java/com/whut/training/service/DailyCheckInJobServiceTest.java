package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.CheckInResultResponse;
import com.whut.training.domain.dto.DailyMakeupRequest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;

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

    @Test
    void positionsAdvanceAndQuotaIsPerUserIncludingMakeupsAfterDeduplication() {
        List<Runnable> tasks = new ArrayList<>();
        var daily = mock(DailyProblemService.class);
        var time = mock(TimeProvider.class);
        var date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        var service = new DailyCheckInJobService(daily, time, tasks::add);
        var user = new User(7L, "owl", null, "password", UserRole.USER);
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
        when(daily.checkIn(user, 100L, date)).thenAnswer(call -> {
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
        var service = new DailyCheckInJobService(mock(DailyProblemService.class), mock(TimeProvider.class), task -> {
            if (tasks.isEmpty()) throw new RejectedExecutionException();
            tasks.add(task);
        });
        var user = new User(7L, "owl", null, "password", UserRole.USER);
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
        DailyProblemService daily = mock(DailyProblemService.class);
        TimeProvider time = mock(TimeProvider.class);
        LocalDate date = LocalDate.of(2026, 10, 15);
        when(time.today()).thenReturn(date);
        User user = new User(7L, "owl", null, "password", UserRole.USER);
        when(daily.checkIn(user, 123L, date))
                .thenThrow(new BusinessException(503, "temporary failure"))
                .thenReturn(new CheckInResultResponse("HARD", true, 123L, "OK", 1900));
        DailyCheckInJobService service = new DailyCheckInJobService(daily, time, Runnable::run);

        var failed = service.submit(user, 123L);
        var retried = service.submit(user, 123L);

        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(retried.status()).isEqualTo("SUCCEEDED");
        assertThat(retried.jobId()).isNotEqualTo(failed.jobId());
        assertThat(service.stats()).isEqualTo(new DailyCheckInJobService.Stats(0, 0, 1, 1, 0, 0));
        verify(daily, times(2)).checkIn(user, 123L, date);
    }

    @Test
    void returnsImmediatelyAndDeduplicatesTheSameSubmission() {
        DailyProblemService dailyProblemService = mock(DailyProblemService.class);
        TimeProvider timeProvider = mock(TimeProvider.class);
        LocalDate submittedDate = LocalDate.of(2026, 8, 2);
        when(timeProvider.today()).thenReturn(submittedDate);
        List<Runnable> queued = new ArrayList<>();
        Executor executor = queued::add;
        DailyCheckInJobService service = new DailyCheckInJobService(dailyProblemService, timeProvider, executor);
        User user = new User(7L, "owl", null, "password", UserRole.USER);
        when(dailyProblemService.checkIn(user, 123L, submittedDate))
                .thenReturn(new CheckInResultResponse("HARD", true, 123L, "OK", 1800));

        var pending = service.submit(user, 123L);
        var duplicate = service.submit(user, 123L);

        assertThat(pending.status()).isEqualTo("PENDING");
        assertThat(duplicate.jobId()).isEqualTo(pending.jobId());
        assertThat(queued).hasSize(1);
        queued.get(0).run();
        var finished = service.get(pending.jobId(), 7L);
        assertThat(finished.status()).isEqualTo("SUCCEEDED");
        assertThat(finished.result().score()).isEqualTo(1800);
        verify(dailyProblemService, times(1)).checkIn(user, 123L, submittedDate);
        assertThatThrownBy(() -> service.get(pending.jobId(), 8L))
                .isInstanceOf(BusinessException.class)
                .hasMessage("forbidden");
    }
}
