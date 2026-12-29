package com.whut.training.service.impl;

import com.whut.training.cache.CacheRevisions;
import com.whut.training.cache.TrainingCaches;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.whut.training.common.TimeProvider;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.service.DailyProblemService;
import com.whut.training.service.LeaderboardService;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class HomeServiceImplTest {

    @Test
    void reusesShortLivedOverviewAndCapsLeaderboardSize() {
        LeaderboardService leaderboardService = mock(LeaderboardService.class);
        DailyProblemRepository dailyProblemRepository = mock(DailyProblemRepository.class);
        DailyProblemService dailyProblemService = mock(DailyProblemService.class);
        TimeProvider timeProvider = mock(TimeProvider.class);
        LocalDate today = LocalDate.of(2026, 8, 9);

        when(timeProvider.today()).thenReturn(today);
        when(dailyProblemRepository.countActiveUsers(7)).thenReturn(12);
        when(leaderboardService.getTop(50, 0)).thenReturn(List.of());
        when(dailyProblemService.ensureTodaySlots()).thenReturn(true);
        when(dailyProblemRepository.findCurrentDailySlotsByDate(today)).thenReturn(List.of());

        var revisions = new CacheRevisions();
        HomeServiceImpl service = new HomeServiceImpl(
                leaderboardService,
                dailyProblemRepository,
                dailyProblemService,
                timeProvider,
                new TrainingCaches(revisions, 5_000, 3_000)
        );

        var first = service.getOverview(999);
        var second = service.getOverview(999);

        assertThat(second).isSameAs(first);
        assertThat(first.getTotalUsers()).isEqualTo(12);
        verify(leaderboardService, times(1)).getTop(50, 0);
        verify(dailyProblemRepository, times(1)).countActiveUsers(7);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            assertThat(service.getOverview(999)).isNotSameAs(first);
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        assertThat(service.getOverview(999)).isSameAs(first);
        revisions.dailyChanged();
        var redrawn = service.getOverview(999);
        assertThat(redrawn).isNotSameAs(first);
        revisions.rankingChanged();
        var updated = service.getOverview(999);
        assertThat(updated).isNotSameAs(redrawn);
        when(timeProvider.today()).thenReturn(today.plusDays(1));
        assertThat(service.getOverview(999)).isNotSameAs(updated);
        verify(dailyProblemRepository).findCurrentDailySlotsByDate(today.plusDays(1));
    }
}
