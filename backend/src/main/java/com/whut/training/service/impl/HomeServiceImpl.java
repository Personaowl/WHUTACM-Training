package com.whut.training.service.impl;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import org.springframework.beans.factory.annotation.Autowired;
import com.whut.training.common.TimeProvider;
import com.whut.training.domain.dto.HomeOverview;
import com.whut.training.domain.dto.LeaderboardItem;
import com.whut.training.repository.DailyProblemRepository;
import com.whut.training.service.DailyProblemService;
import com.whut.training.service.HomeService;
import com.whut.training.service.LeaderboardService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

@Service
public class HomeServiceImpl implements HomeService {

    private final LeaderboardService leaderboardService;
    private final DailyProblemRepository dailyProblemRepository;
    private final DailyProblemService dailyProblemService;
    private final TimeProvider timeProvider;
    private record OverviewKey(LocalDate date, int limit) {}
    private final Cache<OverviewKey, HomeOverview> cache;

    public HomeServiceImpl(LeaderboardService leaderboardService,
                           DailyProblemRepository dailyProblemRepository,
                           DailyProblemService dailyProblemService,
                           TimeProvider timeProvider,
                           @Value("${app.home.cache-ms:3000}") long cacheDurationMillis) {
        this.leaderboardService = leaderboardService;
        this.dailyProblemRepository = dailyProblemRepository;
        this.dailyProblemService = dailyProblemService;
        this.timeProvider = timeProvider;
        cache = Caffeine.newBuilder().maximumSize(4).recordStats()
                .expireAfterWrite(java.time.Duration.ofMillis(Math.max(0, cacheDurationMillis))).build();
    }

    @Autowired
    void bindMetrics(MeterRegistry meters) {
        CaffeineCacheMetrics.monitor(meters, cache, "home");
    }

    @Override
    public HomeOverview getOverview(int topLimit) {
        int normalizedLimit = Math.max(1, Math.min(50, topLimit));
        return cache.get(new OverviewKey(timeProvider.today(), normalizedLimit),
                key -> loadOverview(key.limit(), key.date()));
    }

    private HomeOverview loadOverview(int topLimit, LocalDate today) {
        HomeOverview o = new HomeOverview();
        o.setTotalUsers(dailyProblemRepository.countActiveUsers(7));

        List<LeaderboardItem> top = leaderboardService.getTop(topLimit, 0);
        o.setTopUsers(top);

        boolean problemPoolReady = dailyProblemService.ensureTodaySlots();
        o.setProblemPoolInitializing(!problemPoolReady);
        var slots = dailyProblemRepository.findCurrentDailySlotsByDate(today);
        if (slots != null && !slots.isEmpty()) {
            List<com.whut.training.domain.dto.ProblemView> views = slots.stream()
                    .map(s -> new com.whut.training.domain.dto.ProblemView(
                            s.slot() != null ? s.slot().toUpperCase() : "DAILY",
                            s.date().toString(),
                            s.problemKey(),
                            s.contestId(),
                            s.problemIndex(),
                            s.name(),
                            s.rating(),
                            s.tags(),
                            s.sourceUrl()
                    )).toList();
            o.setTodayProblem(views.isEmpty() ? null : views);
        } else {
            o.setTodayProblem(null);
        }


        int todayCheckedIn = dailyProblemRepository.countCheckedInUsersByDate(today);
        int todaySubmissions = dailyProblemRepository.countSubmissionsByDate(today);
        o.setDailySubmissionSummary(new HomeOverview.DailySubmissionSummary(todaySubmissions, todayCheckedIn));

        return o;
    }

}
