package com.whut.training.domain.dto;

import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;

import java.util.List;

/** A request-scoped response; personal points must never enter the shared overview cache. */
public record HomeOverviewResponse(
        int totalUsers,
        List<LeaderboardItem> topUsers,
        Object todayProblem,
        HomeOverview.DailySubmissionSummary dailySubmissionSummary,
        boolean problemPoolInitializing,
        Long currentUserId,
        MemberType currentUserMemberType,
        int currentUserPoints
) {
    public static HomeOverviewResponse from(HomeOverview overview, User user) {
        return new HomeOverviewResponse(
                overview.getTotalUsers(), overview.getTopUsers(), overview.getTodayProblem(),
                overview.getDailySubmissionSummary(),
                overview.isProblemPoolInitializing(), user.getId(), user.getMemberType(),
                user.getTotalPoints() == null ? 0 : user.getTotalPoints()
        );
    }
}
