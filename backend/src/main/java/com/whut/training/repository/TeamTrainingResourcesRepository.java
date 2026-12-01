package com.whut.training.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class TeamTrainingResourcesRepository {
    private final JdbcTemplate jdbc;

    public TeamTrainingResourcesRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Member> findEligibleMembers(boolean teamOnly) {
        return jdbc.query("""
                SELECT id, COALESCE(NULLIF(display_name, ''), username) AS name, codeforces_handle
                FROM users WHERE NULLIF(TRIM(codeforces_handle), '') IS NOT NULL
                    AND (? = 0 OR member_type = 'ACTIVE_TEAM' OR role IN ('ADMIN', 'SUPER_ADMIN'))
                ORDER BY id
                """, (rs, i) -> new Member(rs.getLong("id"), rs.getString("name"),
                rs.getString("codeforces_handle")), teamOnly ? 1 : 0);
    }

    public List<ActiveMember> findActiveMembers() {
        return jdbc.query("""
                SELECT id, COALESCE(NULLIF(display_name, ''), username) AS name, real_name,
                       NULLIF(TRIM(codeforces_handle), '') AS handle
                FROM users WHERE member_type = 'ACTIVE_TEAM' ORDER BY id
                """, (rs, i) -> new ActiveMember(rs.getLong("id"), rs.getString("name"),
                rs.getString("real_name"), rs.getString("handle")));
    }

    public Optional<String> findStandings(long contestId) {
        return jdbc.query("SELECT payload_json FROM team_training_standings WHERE training_id = ?",
                (rs, i) -> rs.getString(1), contestId).stream().findFirst();
    }

    public void saveStandings(long contestId, long syncedAt, String payload) {
        jdbc.update("""
                INSERT INTO team_training_standings (training_id, synced_at_seconds, payload_json)
                VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE
                synced_at_seconds = VALUES(synced_at_seconds), payload_json = VALUES(payload_json)
                """, contestId, syncedAt, payload);
    }

    public List<FileInfo> listFiles(long contestId) {
        return jdbc.query("""
                SELECT e.id, e.file_name, e.size_bytes, e.uploaded_at_seconds,
                       COALESCE(NULLIF(u.display_name, ''), '队员') AS uploader
                FROM team_training_editorial e LEFT JOIN users u ON e.uploader_id = u.id
                WHERE e.training_id = ? ORDER BY e.id DESC
                """, (rs, i) -> new FileInfo(rs.getLong("id"), rs.getString("file_name"),
                rs.getInt("size_bytes"), rs.getLong("uploaded_at_seconds"), rs.getString("uploader")), contestId);
    }

    public int countFiles(long contestId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM team_training_editorial WHERE training_id = ?",
                Integer.class, contestId);
    }

    public void insertFile(long contestId, long userId, String name, byte[] content, long uploadedAt) {
        jdbc.update("""
                INSERT INTO team_training_editorial (training_id, uploader_id, file_name, size_bytes, uploaded_at_seconds, content)
                VALUES (?, ?, ?, ?, ?, ?)
                """, contestId, userId, name, content.length, uploadedAt, content);
    }

    public Optional<FileContent> readFile(long contestId, long id) {
        return jdbc.query("SELECT file_name, content FROM team_training_editorial WHERE training_id = ? AND id = ?",
                (rs, i) -> new FileContent(rs.getString(1), rs.getBytes(2)), contestId, id).stream().findFirst();
    }

    public boolean deleteFile(long contestId, long id) {
        return jdbc.update("DELETE FROM team_training_editorial WHERE training_id = ? AND id = ?", contestId, id) > 0;
    }

    public record Member(long id, String name, String handle) {}
    public record ActiveMember(long id, String name, String realName, String handle) {}
    public record FileInfo(long id, String name, int size, long uploadedAt, String uploader) {}
    public record FileContent(String name, byte[] bytes) {}
}
