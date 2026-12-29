package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.entity.DailyProblem;
import com.whut.training.domain.entity.DailyProblemSlot;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.repository.ProblemCatalogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class DailySubmissionVerifierTest {
    private final DailyProblemRepository daily = mock(DailyProblemRepository.class);
    private final ProblemPoolService pool = mock(ProblemPoolService.class);
    private final CodeforcesApiService cf = mock(CodeforcesApiService.class);
    private final DailyCheckInRecorder recorder = mock(DailyCheckInRecorder.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final DailyProblemGenerator generator = new DailyProblemGenerator(daily,
            mock(ProblemCatalogRepository.class), pool, time, 1200, 2000, 90, 800, 1400, 1500, 1900, 2000, 2500);
    private final DailySubmissionVerifier verifier = new DailySubmissionVerifier(generator, daily, cf, time, recorder);
    private final User user = new User(7L, "member", null, "hash", UserRole.USER);
    private final LocalDate date = LocalDate.of(2026, 12, 31);

    @BeforeEach void afterMidnight() {
        user.setCodeforcesHandle("owl");
        when(time.today()).thenReturn(date.plusDays(1));
    }

    @Test void recoveryDoesNotGenerateAnUnpublishedDay() {
        assertThatThrownBy(() -> verifier.verifyCheckIn(user, 123L, date))
                .isInstanceOf(BusinessException.class).hasMessageContaining("没有已发布");
        verifyNoInteractions(pool, cf, recorder);
        verify(daily).findCurrentDailySlotsByDate(date);
        verify(daily).findDailyByDate(date);
        verifyNoMoreInteractions(daily);
    }

    @Test void recoveryUsesOnlyPublishedSlotsAndDefersWritingUntilCommit() {
        var slot = new DailyProblemSlot(1L, date, "mid", "321-A", 321, "A", "mid", 1600, "dp", "url", false);
        when(daily.findCurrentDailySlotsByDate(date)).thenReturn(List.of(slot));
        when(cf.getSubmissionStatus("owl", 123L)).thenReturn(Optional.of(
                new CodeforcesApiService.SubmissionStatus(123L, 321, "a", "OK", Instant.EPOCH)));
        var write = verifier.verifyCheckIn(user, 123L, date);
        verifyNoInteractions(pool, recorder);
        verify(daily).findCurrentDailySlotsByDate(date);
        verifyNoMoreInteractions(daily);
        write.get();
        verify(recorder).record(7L, date, "mid", "321-A", 123L, "OK", 1600);
    }

    @Test void recoveryPreservesOldSingleProblemAndNullRating() {
        when(daily.findDailyByDate(date)).thenReturn(Optional.of(
                new DailyProblem(1L, date, "321-A", 321, "A", "single", null, "dp", "url")));
        when(cf.getSubmissionStatus("owl", 123L)).thenReturn(Optional.of(
                new CodeforcesApiService.SubmissionStatus(123L, 321, "A", "OK", Instant.EPOCH)));
        verifier.verifyCheckIn(user, 123L, date).get();
        verifyNoInteractions(pool);
        verify(recorder).record(7L, date, "daily", "321-A", 123L, "OK", 0);
    }
}
