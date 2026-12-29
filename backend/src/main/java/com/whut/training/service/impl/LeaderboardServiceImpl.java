package com.whut.training.service.impl;

import com.whut.training.cache.TrainingCaches;
import com.whut.training.domain.dto.LeaderboardItem;
import com.whut.training.repository.UserRepository;
import com.whut.training.service.LeaderboardService;
import com.whut.training.service.RedisRankingCache;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class LeaderboardServiceImpl implements LeaderboardService {
    private final UserRepository users;
    private final TrainingCaches caches;
    private final RedisRankingCache redis;

    public LeaderboardServiceImpl(UserRepository users, TrainingCaches caches, RedisRankingCache redis) {
        this.users = users;
        this.caches = caches;
        this.redis = redis;
    }

    @Override
    public List<LeaderboardItem> getTop(int limit, int offset) {
        int size = limit <= 0 ? 10 : limit;
        return copy(caches.rankingPage(size, offset,
                () -> users.findTopByTotalPoints(size, offset),
                revision -> loadPage(revision, size, offset)));
    }

    private List<LeaderboardItem> loadPage(long revision, int limit, int offset) {
        boolean shared = (limit == 10 && offset == 0)
                || (limit == 50 && offset >= 0 && offset < 500 && offset % 50 == 0);
        if (shared) {
            var cached = redis.read(revision, limit, offset);
            if (cached != null) return cached;
        }
        var rows = users.findTopByTotalPoints(limit, offset);
        if (shared && TrainingCaches.cacheable(rows)) redis.write(revision, limit, offset, rows);
        return rows;
    }

    @Override
    public int countTotal() {
        return caches.rankingTotal(users::countRankedUsers);
    }

    private static List<LeaderboardItem> copy(List<LeaderboardItem> items) {
        return items.stream().map(item -> {
            var result = new LeaderboardItem();
            result.setUserId(item.getUserId()); result.setUsername(item.getUsername());
            result.setDisplayName(item.getDisplayName()); result.setAvatarUrl(item.getAvatarUrl());
            result.setMemberType(item.getMemberType());
            result.setTotalPoints(item.getTotalPoints()); result.setLastCheckinAt(item.getLastCheckinAt());
            return result;
        }).toList();
    }
}
