package com.whut.training.repository;

import com.whut.training.common.TimeProvider;
import com.whut.training.cache.CacheRevisions;
import com.whut.training.domain.dto.DailyHeatmapItem;
import com.whut.training.domain.dto.DailyProblemHistoryItem;
import com.whut.training.domain.entity.CfProblem;
import com.whut.training.domain.entity.DailyProblem;
import com.whut.training.domain.entity.DailyProblemSlot;
import com.whut.training.domain.entity.UserDailyStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.Statement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 每日题相关仓储。
 *
 * <p>负责每日题位、历史记录、打卡及积分统计的 MySQL 读写。
 */
@Repository
public class DailyProblemRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TimeProvider timeProvider;
    private final CacheRevisions revisions;
    private final RowMapper<DailyProblem> dailyProblemRowMapper = (rs, rowNum) -> new DailyProblem(
            rs.getLong("id"),
            LocalDate.parse(rs.getString("date")),
            rs.getString("problem_key"),
            rs.getInt("contest_id"),
            rs.getString("problem_index"),
            rs.getString("name"),
            (Integer) rs.getObject("rating"),
            rs.getString("tags"),
            rs.getString("source_url")
    );

    private final RowMapper<UserDailyStatus> userDailyStatusRowMapper = (rs, rowNum) -> new UserDailyStatus(
            rs.getLong("user_id"),
            LocalDate.parse(rs.getString("date")),
            rs.getLong("submission_id"),
            rs.getString("verdict"),
            rs.getInt("score")
    );

    private final RowMapper<DailyProblemSlot> dailyProblemSlotRowMapper = (rs, rowNum) -> new DailyProblemSlot(
            rs.getLong("id"),
            LocalDate.parse(rs.getString("date")),
            rs.getString("slot"),
            rs.getString("problem_key"),
            rs.getInt("contest_id"),
            rs.getString("problem_index"),
            rs.getString("name"),
            (Integer) rs.getObject("rating"),
            rs.getString("tags"),
            rs.getString("source_url"),
            rs.getInt("is_redrawn") != 0
    );

    /**
     * 创建每日题仓储。
     *
     * @param jdbcTemplate JDBC 模板。
     */
    public DailyProblemRepository(JdbcTemplate jdbcTemplate, TimeProvider timeProvider, CacheRevisions revisions) {
        this.revisions = revisions;
        this.jdbcTemplate = jdbcTemplate;
        this.timeProvider = timeProvider;
    }

    /**
     * 按日期查询所有题位（含重抽历史）。
     *
     * @param date 日期。
     * @return 题位列表（可能为空）。
     */
    public List<DailyProblemSlot> findDailySlotsByDate(LocalDate date) {
        return jdbcTemplate.query(
                "SELECT id, date, slot, problem_key, contest_id, problem_index, name, rating, tags, source_url, is_redrawn FROM daily_problem_slot WHERE date = ? ORDER BY CASE slot WHEN 'easy' THEN 1 WHEN 'mid' THEN 2 WHEN 'hard' THEN 3 ELSE 4 END, id",
                dailyProblemSlotRowMapper,
                date.toString()
        );
    }

    /**
     * 使指定日期、题位的所有当前有效题失效。
     *
     * <p>题位保留历史重抽记录，因此不能只按第一条记录的 id 更新。一次更新所有
     * {@code is_redrawn = 0} 的记录，可以同时修复旧版本误生成的重复有效题位。
     *
     * @return 本次失效的题位记录数。
     */
    public int markActiveSlotsRedrawn(LocalDate date, String slot) {
        int changed = jdbcTemplate.update(
                "UPDATE daily_problem_slot SET is_redrawn = 1 WHERE date = ? AND slot = ? AND is_redrawn = 0",
                date.toString(),
                slot
        );
        if (changed > 0) revisions.dailyChanged();
        return changed;
    }

    /**
     * 查询某日每个题位当前应展示的题目。
     *
     * <p>正常情况下每个题位只有一条有效记录；查询仍按 slot 取最新 id，作为旧数据
     * 残留或多实例短暂并发时的兜底，确保每个档位至多展示一题。
     */
    public List<DailyProblemSlot> findCurrentDailySlotsByDate(LocalDate date) {
        return jdbcTemplate.query(
                """
                        SELECT s.id, s.date, s.slot, s.problem_key, s.contest_id, s.problem_index,
                               s.name, s.rating, s.tags, s.source_url, s.is_redrawn
                        FROM daily_problem_slot s
                        INNER JOIN (
                            SELECT slot, MAX(id) AS latest_id
                            FROM daily_problem_slot
                            WHERE date = ? AND is_redrawn = 0
                            GROUP BY slot
                        ) latest ON latest.latest_id = s.id
                        ORDER BY CASE s.slot WHEN 'easy' THEN 1 WHEN 'mid' THEN 2 WHEN 'hard' THEN 3 ELSE 4 END
                        """,
                dailyProblemSlotRowMapper,
                date.toString()
        );
    }

    @org.springframework.transaction.annotation.Transactional
    public DailyProblemSlot replaceDailySlot(LocalDate date, String slot, CfProblem problem, String generatedBy) {
        markActiveSlotsRedrawn(date, slot);
        return insertDailySlot(date, slot, problem, generatedBy);
    }

    /**
     * 插入每日题位记录。
     */
    public DailyProblemSlot insertDailySlot(LocalDate date, String slot, CfProblem problem, String generatedBy) {
        String sql = "INSERT INTO daily_problem_slot (date, slot, problem_key, contest_id, problem_index, name, rating, tags, source_url, generated_at, generated_by, is_redrawn) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0)";
        String nowIso = OffsetDateTime.now().toString();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, date.toString());
            statement.setString(2, slot);
            statement.setString(3, problem.problemKey());
            statement.setInt(4, problem.contestId());
            statement.setString(5, problem.problemIndex());
            statement.setString(6, problem.name());
            statement.setObject(7, problem.rating());
            statement.setString(8, problem.tags());
            statement.setString(9, problem.sourceUrl());
            statement.setString(10, nowIso);
            statement.setString(11, generatedBy);
            return statement;
        }, keyHolder);
        Long id = keyHolder.getKey() == null ? null : keyHolder.getKey().longValue();
        revisions.dailyChanged();
        return new DailyProblemSlot(
                id,
                date,
                slot,
                problem.problemKey(),
                problem.contestId(),
                problem.problemIndex(),
                problem.name(),
                problem.rating(),
                problem.tags(),
                problem.sourceUrl(),
                false
        );
    }

    /**
     * 删除指定日期的所有题位。
     */
    public void deleteDailySlotsByDate(LocalDate date) {
        jdbcTemplate.update("DELETE FROM daily_problem_slot WHERE date = ?", date.toString());
        revisions.dailyChanged();
    }

    /**
     * 按日期查询每日题。
     *
     * @param date 日期。
     * @return 每日题。
     */
    public Optional<DailyProblem> findDailyByDate(LocalDate date) {
        List<DailyProblem> rows = jdbcTemplate.query(
                """
                        SELECT id, date, problem_key, contest_id, problem_index, name, rating, tags, source_url
                        FROM daily_problem
                        WHERE date = ?
                        """,
                dailyProblemRowMapper,
                date.toString()
        );
        return rows.stream().findFirst();
    }

    /**
     * 插入每日题快照。
     *
     * @param date        日期。
     * @param problem     题目实体。
     * @param generatedBy 生成来源。
     * @return 插入后的每日题。
     */
    public DailyProblem insertDailyProblem(LocalDate date, CfProblem problem, String generatedBy) {
        String sql = """
                INSERT INTO daily_problem (
                    date, problem_key, contest_id, problem_index, name, rating, tags, source_url, generated_at, generated_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        String nowIso = OffsetDateTime.now().toString();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            statement.setString(1, date.toString());
            statement.setString(2, problem.problemKey());
            statement.setInt(3, problem.contestId());
            statement.setString(4, problem.problemIndex());
            statement.setString(5, problem.name());
            statement.setObject(6, problem.rating());
            statement.setString(7, problem.tags());
            statement.setString(8, problem.sourceUrl());
            statement.setString(9, nowIso);
            statement.setString(10, generatedBy);
            return statement;
        }, keyHolder);
        Long id = keyHolder.getKey() == null ? null : keyHolder.getKey().longValue();
        return new DailyProblem(
                id,
                date,
                problem.problemKey(),
                problem.contestId(),
                problem.problemIndex(),
                problem.name(),
                problem.rating(),
                problem.tags(),
                problem.sourceUrl()
        );
    }

    /** Preserve the previous legacy problem if the new snapshot cannot be saved. */
    @org.springframework.transaction.annotation.Transactional
    public DailyProblem replaceDailyProblem(LocalDate date, CfProblem problem, String generatedBy) {
        deleteDailyByDate(date);
        return insertDailyProblem(date, problem, generatedBy);
    }

    /**
     * 删除指定日期的每日题。
     *
     * @param date 日期。
     */
    public void deleteDailyByDate(LocalDate date) {
        jdbcTemplate.update("DELETE FROM daily_problem WHERE date = ?", date.toString());
    }

    /**
     * 查询用户某天的打卡状态。
     *
     * @param userId 用户 ID。
     * @param date   日期。
     * @return 打卡状态。
     */
    public Optional<UserDailyStatus> findUserDailyStatus(Long userId, LocalDate date) {
        List<UserDailyStatus> rows = jdbcTemplate.query(
                """
                        SELECT user_id, date, submission_id, verdict, score
                        FROM user_daily_status
                        WHERE user_id = ? AND date = ?
                        """,
                userDailyStatusRowMapper,
                userId,
                date.toString()
        );
        return rows.stream().findFirst();
    }

    /** A zero-point completion must remain distinct from an absent problem key. */
    public Map<String, Integer> findSlotScores(Long userId, LocalDate date) {
        Map<String, Integer> scores = new HashMap<>();
        jdbcTemplate.query("""
                SELECT problem_key, score FROM user_daily_slot_status
                WHERE user_id = ? AND date = ?
                """, rs -> {
            scores.put(rs.getString("problem_key"), rs.getInt("score"));
        }, userId, date.toString());
        return scores;
    }

    public Optional<UserDailyStatus> findUserDailySlotStatus(Long userId, LocalDate date, String problemKey) {
        List<UserDailyStatus> rows = jdbcTemplate.query(
                """
                        SELECT user_id, date, submission_id, verdict, score
                        FROM user_daily_slot_status
                        WHERE user_id = ? AND date = ? AND problem_key = ?
                        """,
                userDailyStatusRowMapper,
                userId,
                date.toString(),
                problemKey
        );
        return rows.stream().findFirst();
    }

    public void saveUserDailySlotStatus(Long userId, LocalDate date, String slot, String problemKey,
                                        Long submissionId, String verdict, int score) {
        jdbcTemplate.update(
                """
                        INSERT INTO user_daily_slot_status (
                            user_id, date, slot, problem_key, submission_id, verdict, checked_at, score
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            slot = VALUES(slot),
                            is_makeup = 0,
                            submission_id = VALUES(submission_id),
                            verdict = VALUES(verdict),
                            checked_at = VALUES(checked_at),
                            score = VALUES(score)
                        """,
                userId,
                date.toString(),
                slot,
                problemKey,
                submissionId,
                verdict,
                OffsetDateTime.now().toString(),
                score
        );
        revisions.dailyChanged();
    }

    public void insertMakeup(Long userId, LocalDate date, String slot, String problemKey, Long submissionId) {
        jdbcTemplate.update("""
                INSERT INTO user_daily_slot_status
                    (user_id, date, slot, problem_key, submission_id, verdict, checked_at, score, is_makeup)
                VALUES (?, ?, ?, ?, ?, 'OK', ?, 0, 1)
                """, userId, date.toString(), slot, problemKey, submissionId, OffsetDateTime.now().toString());
        revisions.dailyChanged();
    }

    public boolean usedSubmission(Long userId, Long submissionId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM user_daily_status WHERE user_id = ? AND submission_id = ?)
                    OR EXISTS(SELECT 1 FROM user_daily_slot_status WHERE user_id = ? AND submission_id = ?)
                """, Boolean.class, userId, submissionId, userId, submissionId));
    }

    public int maxUserDailySlotScore(Long userId, LocalDate date) {
        Integer score = jdbcTemplate.queryForObject(
                """
                        SELECT COALESCE(MAX(score), 0)
                        FROM user_daily_slot_status
                        WHERE user_id = ? AND date = ?
                        """,
                Integer.class,
                userId,
                date.toString()
        );
        return score == null ? 0 : score;
    }

    /**
     * 保存今日题打卡结果。
     *
     * @param userId       用户 ID。
     * @param date         日期。
     * @param submissionId 提交 ID。
     * @param verdict      判题结果。
     * @param score        得分。
     */
    public void saveUserDailyStatus(Long userId, LocalDate date, Long submissionId, String verdict, int score) {
        jdbcTemplate.update(
                """
                        INSERT INTO user_daily_status (user_id, date, submission_id, verdict, checked_at, score)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                userId,
                date.toString(),
                submissionId,
                verdict,
                OffsetDateTime.now().toString(),
                score
        );
        revisions.rankingChanged();
    }

    public void upsertUserDailyStatus(Long userId, LocalDate date, Long submissionId, String verdict, int score) {
        jdbcTemplate.update(
                """
                        INSERT INTO user_daily_status (user_id, date, submission_id, verdict, checked_at, score)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON DUPLICATE KEY UPDATE
                            submission_id = VALUES(submission_id),
                            verdict = VALUES(verdict),
                            checked_at = VALUES(checked_at),
                            score = VALUES(score)
                        """,
                userId,
                date.toString(),
                submissionId,
                verdict,
                OffsetDateTime.now().toString(),
                score
        );
        revisions.rankingChanged();
    }

        /**
         * 更新已有的用户当日打卡记录（用于当日得分被更高的提交覆盖）。
         */
    public void updateUserDailyStatus(Long userId, LocalDate date, Long submissionId, String verdict, int score) {
        jdbcTemplate.update(
            "UPDATE user_daily_status SET submission_id = ?, verdict = ?, checked_at = ?, score = ? WHERE user_id = ? AND date = ?",
            submissionId,
            verdict,
            OffsetDateTime.now().toString(),
            score,
            userId,
            date.toString()
        );
        revisions.rankingChanged();
    }

    /**
     * 查询用户在指定区间的每日题历史。
     *
     * @param userId    用户 ID。
     * @param startDate 起始日期。
     * @param endDate   结束日期。
     * @return 历史列表。
     */
    public List<DailyProblemHistoryItem> findDailyHistoryForUser(Long userId, LocalDate startDate, LocalDate endDate) {
        return jdbcTemplate.query(
                """
                        SELECT p.date,
                               p.slot,
                               p.problem_key,
                               p.name,
                               p.rating,
                               p.tags,
                               p.source_url,
                               p.is_redrawn,
                               us.is_makeup,
                               CASE WHEN UPPER(ud.verdict) = 'OK' OR EXISTS (
                                   SELECT 1 FROM user_daily_slot_status done
                                   WHERE done.user_id = ? AND done.date = p.date AND UPPER(done.verdict) = 'OK'
                               ) THEN 1 ELSE 0 END AS day_completed,
                               CASE
                                   WHEN us.submission_id IS NOT NULL THEN us.submission_id
                                   WHEN p.slot = 'daily' OR legacy_status.submission_id IS NOT NULL THEN ud.submission_id
                                   ELSE NULL
                               END AS submission_id,
                               CASE
                                   WHEN us.submission_id IS NOT NULL THEN us.verdict
                                   WHEN p.slot = 'daily' OR legacy_status.submission_id IS NOT NULL THEN ud.verdict
                                   ELSE NULL
                               END AS verdict,
                               CASE
                                   WHEN us.submission_id IS NOT NULL THEN us.score
                                   WHEN p.slot = 'daily' OR legacy_status.submission_id IS NOT NULL THEN ud.score
                                   ELSE NULL
                               END AS score
                        FROM (
                            SELECT date, slot, problem_key, name, rating, tags, source_url, is_redrawn
                            FROM daily_problem_slot
                            WHERE date BETWEEN ? AND ? AND is_redrawn = 0
                            UNION ALL
                            SELECT d.date,
                                   'daily' AS slot,
                                   d.problem_key,
                                   d.name,
                                   d.rating,
                                   d.tags,
                                   d.source_url,
                                   0 AS is_redrawn
                            FROM daily_problem d
                            WHERE d.date BETWEEN ? AND ?
                              AND NOT EXISTS (
                                  SELECT 1 FROM daily_problem_slot s
                                  WHERE s.date = d.date
                              )
                        ) p
                        LEFT JOIN user_daily_slot_status us
                            ON us.user_id = ? AND us.date = p.date AND us.problem_key = p.problem_key
                        LEFT JOIN user_daily_status ud
                            ON ud.user_id = ? AND ud.date = p.date
                        LEFT JOIN user_daily_status legacy_status
                            ON legacy_status.id = ud.id AND p.slot IN ('easy', 'hard') AND ud.score = p.rating
                            AND NOT EXISTS (SELECT 1 FROM user_daily_slot_status recorded
                                            WHERE recorded.user_id = ud.user_id AND recorded.date = ud.date
                                              AND recorded.is_makeup = 0)
                        ORDER BY p.date DESC, CASE p.slot WHEN 'easy' THEN 1 WHEN 'mid' THEN 2 WHEN 'hard' THEN 3 ELSE 4 END
                        """,
                (rs, rowNum) -> new DailyProblemHistoryItem(
                        rs.getString("date"),
                        rs.getString("slot"),
                        rs.getString("problem_key"),
                        rs.getString("name"),
                        rs.getObject("rating", Integer.class),
                        rs.getString("tags"),
                        rs.getString("source_url"),
                        rs.getInt("is_redrawn") != 0,
                        rs.getObject("submission_id") != null,
                        rs.getObject("submission_id", Long.class),
                        rs.getString("verdict"),
                        rs.getObject("score", Integer.class),
                        rs.getBoolean("is_makeup"),
                        rs.getBoolean("day_completed")
                ),
                userId,
                startDate.toString(),
                endDate.toString(),
                startDate.toString(),
                endDate.toString(),
                userId,
                userId
        );
    }

    public int countCheckedInUsersByDate(LocalDate date) {
        Integer c = jdbcTemplate.queryForObject(
                """
                        SELECT COUNT(DISTINCT user_id)
                        FROM (
                            SELECT user_id FROM user_daily_status WHERE date = ?
                            UNION
                            SELECT user_id FROM user_daily_slot_status WHERE date = ?
                        ) t
                        """,
                Integer.class,
                date.toString(),
                date.toString()
        );
        return c == null ? 0 : c;
    }

    public int countSubmissionsByDate(LocalDate date) {
        Integer c = jdbcTemplate.queryForObject(
                """
                        SELECT
                            (SELECT COUNT(1) FROM user_daily_slot_status WHERE date = ?)
                            +
                            (SELECT COUNT(1)
                             FROM user_daily_status uds
                             WHERE uds.date = ?
                               AND NOT EXISTS (
                                   SELECT 1
                                   FROM user_daily_slot_status uss
                                   WHERE uss.user_id = uds.user_id
                                     AND uss.date = uds.date
                               ))
                        """,
                Integer.class,
                date.toString(),
                date.toString()
        );
        return c == null ? 0 : c;
    }

    public int countActiveUsers(int days) {
        LocalDate since = timeProvider.today().minusDays(days - 1L);
        Integer c = jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT user_id) FROM user_daily_status WHERE date >= ?",
                Integer.class,
                since.toString()
        );
        return c == null ? 0 : c;
    }

    public List<DailyHeatmapItem> findHeatmapForUser(Long userId, int days) {
        LocalDate endDate = timeProvider.today();
        LocalDate startDate = endDate.minusDays(days - 1L);
        List<DailyHeatmapItem> items = jdbcTemplate.query(
                "SELECT date, score FROM user_daily_status WHERE user_id = ? AND date BETWEEN ? AND ? ORDER BY date ASC",
                (rs, rowNum) -> new DailyHeatmapItem(
                        rs.getString("date"),
                        rs.getInt("score"),
                        0 // colorLevel computed in service
                ),
                userId, startDate.toString(), endDate.toString()
        );

        int maxScore = items.stream().mapToInt(DailyHeatmapItem::score).max().orElse(1);
        return items.stream()
                .map(item -> new DailyHeatmapItem(item.date(), item.score(),
                        item.score() > 0 && maxScore > 0
                                ? Math.max(1, Math.min(4, (int) Math.ceil(item.score() * 4.0 / maxScore)))
                                : 0))
                .toList();
    }

}
