package com.whut.training.repository;

import com.whut.training.domain.dto.TeamTrainingContest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class TeamTrainingContestRepository {
    private static final String VISIBLE = " FROM team_training_contest WHERE (? = 1 OR team_only = 0)";
    private static final RowMapper<TeamTrainingContest> ROW = (rs, i) -> new TeamTrainingContest(
            rs.getLong("id"), rs.getString("contest_id"), rs.getString("title"), rs.getString("contest_url"),
            rs.getString("invitation_url"), rs.getObject("starts_at_seconds", Long.class),
            rs.getString("note"), rs.getBoolean("team_only"));

    private final JdbcTemplate jdbc;

    public TeamTrainingContestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int countVisible(boolean canReadTeamOnly) {
        return jdbc.queryForObject("SELECT COUNT(*)" + VISIBLE, Integer.class, canReadTeamOnly ? 1 : 0);
    }

    public List<TeamTrainingContest> listVisible(boolean canReadTeamOnly, int limit, long offset) {
        return jdbc.query("""
                SELECT id, contest_id, title, contest_url, invitation_url, starts_at_seconds, note, team_only
                """ + VISIBLE + " ORDER BY id DESC LIMIT ? OFFSET ?", ROW, canReadTeamOnly ? 1 : 0, limit, offset);
    }

    public Optional<TeamTrainingContest> findVisible(long id, boolean canReadTeamOnly, boolean lock) {
        return jdbc.query("""
                SELECT id, contest_id, title, contest_url, invitation_url, starts_at_seconds, note, team_only
                """ + VISIBLE + " AND id = ?" + (lock ? " FOR UPDATE" : ""),
                ROW, canReadTeamOnly ? 1 : 0, id).stream().findFirst();
    }

    public void insert(TeamTrainingContest contest) {
        jdbc.update("""
                INSERT INTO team_training_contest
                    (contest_id, title, contest_url, invitation_url, starts_at_seconds, note, team_only)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, contest.contestId(), contest.title(), contest.contestUrl(), contest.invitationUrl(),
                contest.startsAtSeconds(), contest.note(), contest.teamOnly());
    }

    public boolean update(TeamTrainingContest contest) {
        return jdbc.update("""
                UPDATE team_training_contest SET title = ?, contest_url = ?, invitation_url = ?,
                    starts_at_seconds = ?, note = ?, team_only = ? WHERE id = ? AND contest_id = ?
                """, contest.title(), contest.contestUrl(), contest.invitationUrl(), contest.startsAtSeconds(),
                contest.note(), contest.teamOnly(), contest.id(), contest.contestId()) > 0;
    }

    public boolean delete(long id) {
        return jdbc.update("DELETE FROM team_training_contest WHERE id = ?", id) > 0;
    }
}
