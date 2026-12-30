package com.whut.training.service;

import com.whut.training.common.TimeProvider;
import com.whut.training.domain.entity.User;
import com.whut.training.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.*;
import java.util.*;

@Service
public class WeeklyReviewService {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final WeeklyActivityRepository activity;
    private final ContestArchiveRepository archive;
    private final CodeforcesProfileSnapshotRepository snapshots;
    private final CodeforcesProfileService profiles;
    private final UpsolvePlanRepository plans;
    private final TimeProvider time;
    private final boolean syncEnabled;
    private long cursor;
    private LocalDate batchDate;

    public WeeklyReviewService(WeeklyActivityRepository activity, ContestArchiveRepository archive,
            CodeforcesProfileSnapshotRepository snapshots, CodeforcesProfileService profiles,
            UpsolvePlanRepository plans, TimeProvider time,
            @Value("${app.weekly-training.review-sync-enabled:true}") boolean syncEnabled) {
        this.activity = activity;
        this.archive = archive;
        this.snapshots = snapshots;
        this.profiles = profiles;
        this.plans = plans;
        this.time = time;
        this.syncEnabled = syncEnabled;
    }

    // One pass a day, staggered behind the existing bounded CF worker and rate limiter.
    @Scheduled(initialDelay = 90000, fixedDelay = 30000)
    public void refreshNext() {
        if (!syncEnabled) return;
        var today = time.today();
        long cutoff = today.atTime(4,0).atZone(ZONE).toEpochSecond();
        if (time.nowEpochSecond() < cutoff) return;
        if (!today.equals(batchDate)) {
            batchDate = today;
            cursor = 0;
        }
        if (cursor < 0) return;
        Long next = activity.nextDue(cursor, WeeklyTrainingService.weekStart(today), cutoff);
        cursor = next == null ? -1 : next;
        if (next != null) profiles.refreshInBackground(next);
    }

    public record Race(String platform, String id, String name, String url, long end, int rank,
                       Double points, Integer solved, Integer problems, Integer performance, Integer delta) {}
    public record Board(List<Race> races, int available, int missing, Long lastAttempt) {}
    public record Review(LocalDate week, boolean cfBound, boolean atBound, boolean refreshing, long until,
                         WeeklyPractice practice, WeeklyPractice previous, Board contests, Board priorContests,
                         Map<String,Boolean> plans) {}

    public Review read(User user, LocalDate week) {
        String cf = handle(user.getCodeforcesHandle()), at = handle(user.getAtcoderHandle());
        long id = user.getId();
        long now = time.nowEpochSecond();
        long start = week.atStartOfDay(ZONE).toEpochSecond();
        long end = week.plusWeeks(1).atStartOfDay(ZONE).toEpochSecond();
        long until = Math.min(now+1, end);
        var current = cf == null ? null : activity.find(id,cf,week);
        var thisWeek = WeeklyTrainingService.weekStart(time.today());
        boolean recent = !week.isBefore(thisWeek.minusWeeks(2));
        boolean refresh = syncEnabled && cf != null && recent && (current == null ||
                current.syncedAt() < Math.min(end, now - 1800)) && profiles.refreshInBackground(id);
        long period = end-start;
        // Use the exact same elapsed time for both samples, not an entire previous week.
        long sampled = current != null && until < end ? Math.min(until, current.syncedAt()+1) : until;
        var practice = WeeklyPractice.summarize(current,start,sampled);
        var previous = current == null ? null : WeeklyPractice.summarize(activity.find(id,cf,week.minusWeeks(1)),
                start-period,sampled-period);
        var links = practice == null ? List.<String>of() :
                practice.pending().stream().map(WeeklyPractice.Problem::link).toList();
        var deltas = new HashMap<String,Integer>();
        if (cf != null) snapshots.find(id,cf).ifPresent(snapshot -> {
            var history = snapshot.overview().ratingHistory();
            if (history != null) for (var race : history) {
                if (race.contestId() != null) deltas.put(race.contestId().toString(),race.ratingChange());
            }
        });
        return new Review(week,cf!=null,at!=null,refresh,until-1,practice,previous,
                board(cf,at,start,until,deltas), board(cf,at,start-period,until-period,deltas),
                plans.statuses(id,links));
    }

    public record PosterStats(Integer solved, Integer contests, Integer activeDays,
                              boolean partial, boolean missingBoards) {}

    // Only read local snapshots. No profile refresh, per-member HTTP, rating history or personal notes.
    public Map<Long, PosterStats> poster(LocalDate week, List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        long start = week.atStartOfDay(ZONE).toEpochSecond();
        long end = week.plusWeeks(1).atStartOfDay(ZONE).toEpochSecond();
        long until = Math.min(end, time.nowEpochSecond() + 1);
        var sheets = archive.weeklySheets(start, until);
        var results = new HashMap<Long, PosterStats>();
        activity.forPoster(week, ids, row -> {
            var board = board(handle(row.cf()), handle(row.at()), sheets, Map.of());
            var sample = row.activity();
            long cutoff = sample != null && until < end ? Math.min(until, sample.syncedAt()+1) : until;
            var cf = WeeklyPractice.summarize(sample, start, cutoff);
            results.put(row.id(), new PosterStats(cf == null ? null : cf.solved(),
                    board.available() == 0 ? null : board.races().size(),
                    cf == null ? null : cf.activeDays(), cf != null && cf.partial(), board.missing() > 0));
        });
        return results;
    }

    private Board board(String cf, String at, long start, long until, Map<String,Integer> deltas) {
        if (cf == null && at == null) return new Board(List.of(),0,0,null);
        return board(cf, at, archive.weeklySheets(start, until), deltas);
    }

    private Board board(String cf, String at, List<ContestArchiveRepository.ResultSheet> sheets, Map<String,Integer> deltas) {
        var races = new ArrayList<Race>();
        int available = 0, missing = 0;
        Long last = null;
        if (cf == null && at == null) return new Board(List.of(),0,0,null);
        for (var sheet : sheets) {
            var contest = sheet.contest();
            boolean codeforces = "CODEFORCES".equals(contest.platform());
            String handle = codeforces ? cf : at;
            if (handle == null) continue;
            if (sheet.attemptedAt()!=null && (last == null || sheet.attemptedAt()>last)) last = sheet.attemptedAt();
            if (sheet.results() == null) {
                missing++;
                continue;
            }
            available++;
            var score = sheet.results().stream().filter(row -> handle.equalsIgnoreCase(row.handle()))
                    .min(Comparator.comparingInt(row -> row.rank())).orElse(null);
            if (score == null) continue;
            Integer delta = codeforces ? deltas.get(contest.contestId()) : null;
            if (score.oldRating()!=null && score.newRating()!=null) delta = score.newRating()-score.oldRating();
            boolean details = codeforces && score.scores()!=null && !score.scores().isEmpty();
            Integer solved = details ? (int)score.scores().stream().filter(p -> p!=null && p>0).count() : null;
            races.add(new Race(contest.platform(),contest.contestId(),contest.name(),contest.url(),
                    contest.endSeconds(),score.rank(),score.points(),solved,details ? score.scores().size() : null,
                    score.performance(),delta));
        }
        races.sort(Comparator.comparingLong(Race::end).reversed());
        return new Board(races,available,missing,last);
    }

    private static String handle(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
