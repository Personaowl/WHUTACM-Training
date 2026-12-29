package com.whut.training.service;

import com.whut.training.repository.WeeklyActivityRepository.Activity;
import com.whut.training.service.CodeforcesApiService.CodeforcesSubmission;
import java.util.*;

public record WeeklyPractice(long syncedAt, boolean partial, int submissions, int accepted, int attempted,
                             int solved, Integer average, Integer highest, int activeDays, int[] days,
                             int[] difficulties, List<Tag> tags, List<Problem> pending) {
    public record Tag(String name, int count) {}
    public record Problem(String index, String title, String link) {}
    private static final int DAY = 86400;

    static WeeklyPractice summarize(Activity activity, long start, long until) {
        if (activity == null) return null;
        var attempted = new LinkedHashMap<String,CodeforcesSubmission>();
        var solved = new LinkedHashMap<String,CodeforcesSubmission>();
        List<Set<String>> daily = new ArrayList<>();
        for (int i = 0; i < 7; i++) daily.add(new HashSet<>());
        int submissions = 0, accepted = 0;
        for (var row : activity.entries()) {
            Long time = row.creationTimeSeconds();
            if (time == null || time < start || time >= until) continue;
            submissions++;
            boolean ok = "OK".equals(row.verdict());
            if (ok) accepted++;
            var key = row.problemKey();
            if (key == null) continue;
            attempted.putIfAbsent(key, row);
            if (ok) {
                daily.get((int)((time - start) / DAY)).add(key);
                solved.putIfAbsent(key, row);
            }
        }
        var ratings = new IntSummaryStatistics();
        var counts = new HashMap<String,Integer>();
        int[] bands = new int[5];
        for (var row : solved.values()) {
            Integer r = row.rating();
            if (r != null) ratings.accept(r);
            bands[r == null ? 4 : r < 1200 ? 0 : r < 1600 ? 1 : r < 2000 ? 2 : 3]++;
            if (row.tags() != null) for (String tag : row.tags()) counts.merge(tag,1,Integer::sum);
        }
        var tags = counts.entrySet().stream().map(e -> new Tag(e.getKey(), e.getValue()))
                .sorted(Comparator.comparingInt(Tag::count).reversed().thenComparing(Tag::name)).limit(6).toList();
        int attempts = attempted.size();
        attempted.keySet().removeAll(solved.keySet());
        var pending = attempted.values().stream().filter(row -> row.contestId() != null && row.contestId() > 0
                && row.problemIndex() != null && row.problemIndex().matches("[a-zA-Z0-9]+"))
                .map(row -> {
                    var id = row.contestId();
                    var url = id >= 100000 ? "gym/" + id + "/problem/" : "problemset/problem/" + id + "/";
                    return new Problem(id + row.problemIndex(), Objects.toString(row.problemName(), "Codeforces"),
                            UpsolveProblemLink.normalize("https://codeforces.com/" + url + row.problemIndex()));
                }).toList();
        var days = daily.stream().mapToInt(Set::size).toArray();
        return new WeeklyPractice(activity.syncedAt(), activity.truncated() || activity.syncedAt()+1 < until,
                submissions, accepted, attempts, solved.size(),
                ratings.getCount() == 0 ? null : (int)Math.round(ratings.getAverage()),
                ratings.getCount() == 0 ? null : ratings.getMax(), (int)Arrays.stream(days).filter(n -> n>0).count(),
                days, bands, tags, pending);
    }
}
