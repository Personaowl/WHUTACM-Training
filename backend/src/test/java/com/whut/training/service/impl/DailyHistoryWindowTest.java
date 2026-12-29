package com.whut.training.service.impl;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.service.DailyProblemGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.LocalDate;
import static org.mockito.Mockito.*;

class DailyHistoryWindowTest {
    private final DailyProblemRepository daily = mock(DailyProblemRepository.class);
    private final TimeProvider time = mock(TimeProvider.class);
    private final LocalDate today = LocalDate.of(2026, 3, 1);
    private final User user = new User(7L, "history-user", null, "hash", UserRole.USER);
    private final DailyProblemServiceImpl service = new DailyProblemServiceImpl(daily,
            mock(DailyProblemGenerator.class), time);

    @BeforeEach void setup() {
        when(time.today()).thenReturn(today);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE, 30, 31, 365, Integer.MAX_VALUE})
    void defaultLegacyAndOversizedRequestsAreLimitedToThirtyInclusiveDays(int days) {
        service.getHistory(user, days);
        verify(daily).findDailyHistoryForUser(user.getId(), LocalDate.of(2026, 1, 31), today);
        verify(daily, never()).deleteDailyByDate(any());
        verify(daily, never()).deleteDailySlotsByDate(any());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 7, 29})
    void shorterWindowsArePreserved(int days) {
        service.getHistory(user, days);
        verify(daily).findDailyHistoryForUser(user.getId(), today.minusDays(days - 1L), today);
    }
}
