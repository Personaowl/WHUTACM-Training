package com.whut.training.repository;

import com.whut.training.domain.dto.TeamTrainingContest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class TeamTrainingContestRepository {
    // Keep legacy metadata in storage for rollbacks; current readers do not use it.
    private static final String SELECT = """
            SELECT id, contest_id, title, contest_url, invitation_url FROM team_training_contest
            """;
    private static final RowMapper<TeamTrainingContest> ROW = (rs, i) -> new TeamTrainingContest(
            rs.getLong("id"), rs.getString("contest_id"), rs.getString("title"), rs.getString("contest_url"),
            rs.getString("invitation_url"));

    private final JdbcTemplate jdbc;

    public TeamTrainingContestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM team_training_contest", Integer.class);
    }

    public List<TeamTrainingContest> list(int limit, long offset) {
        return jdbc.query(SELECT + " ORDER BY id DESC LIMIT ? OFFSET ?", ROW, limit, offset);
    }

    public Optional<TeamTrainingContest> find(long id, boolean lock) {
        return jdbc.query(SELECT + " WHERE id = ?" + (lock ? " FOR UPDATE" : ""), ROW, id).stream().findFirst();
    }

    public void insert(TeamTrainingContest contest) {
        jdbc.update("""
                INSERT INTO team_training_contest
                    (contest_id, title, contest_url, invitation_url, team_only)
                VALUES (?, ?, ?, ?, 0)
                """, contest.contestId(), contest.title(), contest.contestUrl(), contest.invitationUrl());
    }

    public boolean update(TeamTrainingContest contest) {
        return jdbc.update("""
                UPDATE team_training_contest SET title = ?, contest_url = ?, invitation_url = ?
                    WHERE id = ? AND contest_id = ?
                """, contest.title(), contest.contestUrl(), contest.invitationUrl(), contest.id(), contest.contestId()) > 0;
    }

    public boolean delete(long id) {
        return jdbc.update("DELETE FROM team_training_contest WHERE id = ?", id) > 0;
    }
}
