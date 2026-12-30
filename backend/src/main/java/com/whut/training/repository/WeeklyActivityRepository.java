package com.whut.training.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.service.CodeforcesApiService.CodeforcesSubmission;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Repository
public class WeeklyActivityRepository {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public WeeklyActivityRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public record Activity(long syncedAt, boolean truncated, List<CodeforcesSubmission> entries) {}

    // Retain timestamps for comparisons at the same weekday and time, even across New Year.
    @Transactional
    public void save(long user, String handle, Instant at, List<CodeforcesSubmission> entries, boolean capped) {
        var monday = at.atZone(ZONE).toLocalDate().with(DayOfWeek.MONDAY);
        long oldest = entries.stream().map(CodeforcesSubmission::creationTimeSeconds)
                .filter(Objects::nonNull).mapToLong(Long::longValue).min().orElse(Long.MAX_VALUE);
        for (int offset = 0; offset < 3; offset++) {
            LocalDate week = monday.minusWeeks(offset);
            long start = week.atStartOfDay(ZONE).toEpochSecond();
            long end = week.plusWeeks(1).atStartOfDay(ZONE).toEpochSecond();
            boolean truncated = capped && oldest >= start;
            // Never overwrite an earlier, more complete snapshot with a truncated tail.
            if (truncated && offset > 0) continue;
            var rows = entries.stream().filter(s -> s.creationTimeSeconds() != null
                    && s.creationTimeSeconds() >= start && s.creationTimeSeconds() < end).toList();
            try {
                jdbc.update("""
                        INSERT INTO weekly_cf_activity(user_id,handle,week_start,synced_at,truncated,activity_json)
                        VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE synced_at=VALUES(synced_at),
                        truncated=VALUES(truncated), activity_json=VALUES(activity_json)
                        """, user, handle, week.toString(), at.getEpochSecond(), truncated, mapper.writeValueAsString(rows));
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Cannot store weekly activity", e);
            }
        }
    }

    public Activity find(long user, String handle, LocalDate week) {
        return jdbc.query("""
                SELECT synced_at,truncated,activity_json FROM weekly_cf_activity
                WHERE user_id=? AND handle=? AND week_start=?
                """, (rs,n) -> decode(rs.getLong(1),rs.getBoolean(2),rs.getString(3)),
                user, handle, week.toString()).stream().findFirst().orElse(null);
    }

    private Activity decode(long syncedAt, boolean truncated, String json) {
        if (json == null) return null;
        try {
            return new Activity(syncedAt, truncated, Arrays.asList(mapper.readValue(json, CodeforcesSubmission[].class)));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Invalid weekly activity", e);
        }
    }

    public record MemberActivity(long id, String cf, String at, Activity activity) {}

    public void forPoster(LocalDate week, List<Long> ids, java.util.function.Consumer<MemberActivity> consume) {
        if (ids.isEmpty()) return;
        var args = new ArrayList<Object>();
        args.add(week.toString());
        args.addAll(ids);
        jdbc.query("""
                SELECT u.id, u.codeforces_handle, u.atcoder_handle, w.synced_at, w.truncated, w.activity_json
                FROM users u LEFT JOIN weekly_cf_activity w
                    ON u.id=w.user_id AND w.handle=u.codeforces_handle AND w.week_start=?
                WHERE u.id IN (%s)
                """.formatted(String.join(",", Collections.nCopies(ids.size(), "?"))), rs -> {
            consume.accept(new MemberActivity(rs.getLong(1), rs.getString(2), rs.getString(3),
                    decode(rs.getLong(4), rs.getBoolean(5), rs.getString(6))));
        }, args.toArray());
    }

    public Long nextDue(long after, LocalDate week, long since) {
        return jdbc.query("""
                SELECT u.id FROM users u LEFT JOIN weekly_cf_activity w
                ON w.user_id=u.id AND w.handle=u.codeforces_handle AND w.week_start=?
                WHERE u.id>? AND NULLIF(TRIM(u.codeforces_handle),'') IS NOT NULL
                AND (w.synced_at IS NULL OR w.synced_at<?) ORDER BY u.id LIMIT 1
                """, (rs,n) -> rs.getLong(1), week.toString(), after, since).stream().findFirst().orElse(null);
    }
}
