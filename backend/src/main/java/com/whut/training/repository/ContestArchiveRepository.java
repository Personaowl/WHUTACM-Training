package com.whut.training.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.ContestArchive.*;
import com.whut.training.domain.dto.UpcomingContestItem;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Repository
public class ContestArchiveRepository {
    public static final long WINDOW = 14 * 86400L;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public ContestArchiveRepository(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    // Schedule refreshes must not replace a good results snapshot with an empty one.
    public void remember(List<UpcomingContestItem> items, Instant now) {
        var args = items.stream().filter(c -> c.durationMinutes() > 0 && c.contestId().matches("[a-zA-Z0-9_-]{1,100}")
                        && c.endSeconds() > now.getEpochSecond() - WINDOW)
                .map(c -> new Object[]{c.platform(), c.contestId(), c.endSeconds(), encode(c)}).toList();
        if (!args.isEmpty()) jdbc.batchUpdate("""
                INSERT INTO contest_archive(platform, contest_id, ends_at, schedule_json) VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE ends_at=VALUES(ends_at), schedule_json=VALUES(schedule_json)
                """, args);
    }

    public List<UpcomingContestItem> ended(long now) {
        return jdbc.query("""
                SELECT schedule_json FROM contest_archive WHERE ends_at > ? AND ends_at <= ?
                ORDER BY ends_at DESC, platform, contest_id
                """, (rs, n) -> decode(rs.getString(1), UpcomingContestItem.class), now - WINDOW, now);
    }

    public List<UpcomingContestItem> due(long now, long lastDailyRun) {
        return jdbc.query("""
                SELECT schedule_json FROM contest_archive WHERE ends_at > ? AND ends_at <= ?
                AND platform IN ('CODEFORCES','ATCODER','NOWCODER')
                AND (attempted_at IS NULL OR attempted_at < ? OR
                     (attempted_at <= ? AND (problems_json IS NULL OR
                       (platform <> 'NOWCODER' AND results_json IS NULL))))
                ORDER BY ends_at DESC
                """, (rs,n) -> decode(rs.getString(1), UpcomingContestItem.class),
                now - WINDOW, now, lastDailyRun, now - 3600);
    }

    @Transactional
    public void expire(long now) {
        jdbc.update("""
                INSERT INTO weekly_contest_history(platform,contest_id,ends_at,schedule_json,results_json,attempted_at)
                SELECT platform,contest_id,ends_at,schedule_json,results_json,attempted_at FROM contest_archive
                WHERE ends_at <= ? AND platform IN ('CODEFORCES','ATCODER')
                ON DUPLICATE KEY UPDATE ends_at=VALUES(ends_at), schedule_json=VALUES(schedule_json),
                  results_json=COALESCE(VALUES(results_json),weekly_contest_history.results_json),
                  attempted_at=VALUES(attempted_at)
                """, now - WINDOW);
        jdbc.update("DELETE FROM contest_archive WHERE ends_at <= ?", now - WINDOW);
    }

    public void update(UpcomingContestItem c, Snapshot data, long now) {
        jdbc.update("""
                UPDATE contest_archive SET problems_json=COALESCE(?, problems_json),
                results_json=COALESCE(?, results_json), attempted_at=?
                WHERE platform=? AND contest_id=? AND ends_at=?
                """, encode(data.problems()), encode(data.results()), now, c.platform(), c.contestId(), c.endSeconds());
    }

    public Optional<Snapshot> find(String platform, String id, long now) {
        return jdbc.query("""
                SELECT problems_json, results_json FROM contest_archive
                WHERE platform=? AND contest_id=? AND ends_at > ? AND ends_at <= ?
                """, (rs,n) -> new Snapshot(list(rs.getString(1), Problem[].class), list(rs.getString(2), Score[].class)),
                platform, id, now - WINDOW, now).stream().findFirst();
    }

    public record ResultSheet(UpcomingContestItem contest, List<Score> results, Long attemptedAt) {}

    public List<ResultSheet> weeklySheets(long start, long end) {
        return jdbc.query("""
                SELECT schedule_json,results_json,attempted_at FROM contest_archive
                WHERE ends_at>=? AND ends_at<? AND platform IN ('CODEFORCES','ATCODER')
                UNION ALL
                SELECT schedule_json,results_json,attempted_at FROM weekly_contest_history
                WHERE ends_at>=? AND ends_at<?
                """, (rs,n) -> new ResultSheet(decode(rs.getString(1), UpcomingContestItem.class),
                list(rs.getString(2), Score[].class), rs.getObject(3, Long.class)), start, end, start, end);
    }

    public List<Member> members(String platform) {
        String handle = switch (platform) {
            case "CODEFORCES" -> "codeforces_handle";
            case "ATCODER" -> "atcoder_handle";
            default -> null;
        };
        if (handle == null) return List.of();
        return jdbc.query("SELECT id, display_name, " + handle + " FROM users WHERE " + handle + " IS NOT NULL",
                (rs,n) -> new Member(rs.getLong(1), rs.getString(2), rs.getString(3).strip()));
    }

    private String encode(Object data) {
        if (data == null) return null;
        try { return mapper.writeValueAsString(data); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private <T> T decode(String data, Class<T> type) {
        try { return mapper.readValue(data, type); }
        catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private <T> List<T> list(String data, Class<T[]> type) {
        return data == null ? null : Arrays.asList(decode(data, type));
    }
}
