package com.whut.training.repository;

import com.whut.training.domain.dto.AdminUserDirectoryEntry;
import com.whut.training.domain.dto.LeaderboardItem;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class UserRepository {

    private final JdbcTemplate jdbcTemplate;
    private final java.util.concurrent.atomic.AtomicLong rankingVersion = new java.util.concurrent.atomic.AtomicLong();

    public long rankingVersion() { return rankingVersion.get(); }

    /** Invalidate both before and after transaction completion; never cache an intermediate write. */
    public void invalidateRanking() {
        rankingVersion.incrementAndGet();
        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCompletion(int status) { rankingVersion.incrementAndGet(); }
                    });
        }
    }

    private static final String SELECT_COLUMNS =
            "id, username, email, password, role, uid, codeforces_rating, max_rating, is_online, last_online_time_seconds, avatar_url, avatar_customized, total_points, display_name, real_name, college, class_name, bio, " +
                    "codeforces_handle, pending_codeforces_handle, codeforces_binding_started_at_seconds, " +
                    "atcoder_handle, pending_atcoder_handle, atcoder_binding_token, atcoder_binding_started_at_seconds, atcoder_verified_at_seconds, " +
                    "member_type, show_problem_tags";

    private final RowMapper<User> userRowMapperWithPoints = (rs, rowNum) -> {
        User u = new User(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("email"),
                rs.getString("password"),
                parseRole(rs.getString("role")),
                (Integer) rs.getObject("codeforces_rating"),
                (Integer) rs.getObject("max_rating"),
                parseOnline(rs.getObject("is_online")),
                parseLongValue(rs.getObject("last_online_time_seconds")),
                rs.getString("avatar_url"),
                parseLongValue(rs.getObject("uid"))
        );
        Object tp = rs.getObject("total_points");
        if (tp != null) {
            if (tp instanceof Number n) {
                u.setTotalPoints(n.intValue());
            } else {
                try {
                    u.setTotalPoints(Integer.parseInt(tp.toString()));
                } catch (Exception ignored) {
                }
            }
        }
        u.setDisplayName(rs.getString("display_name"));
        u.setRealName(rs.getString("real_name"));
        u.setCollege(rs.getString("college"));
        u.setClassName(rs.getString("class_name"));
        u.setBio(rs.getString("bio"));
        u.setAvatarCustomized(parseOnline(rs.getObject("avatar_customized")));
        u.setCodeforcesHandle(rs.getString("codeforces_handle"));
        u.setPendingCodeforcesHandle(rs.getString("pending_codeforces_handle"));
        u.setCodeforcesBindingStartedAtSeconds(parseLongValue(rs.getObject("codeforces_binding_started_at_seconds")));
        u.setAtcoderHandle(rs.getString("atcoder_handle"));
        u.setPendingAtcoderHandle(rs.getString("pending_atcoder_handle"));
        u.setAtcoderBindingToken(rs.getString("atcoder_binding_token"));
        u.setAtcoderBindingStartedAtSeconds(parseLongValue(rs.getObject("atcoder_binding_started_at_seconds")));
        u.setAtcoderVerifiedAtSeconds(parseLongValue(rs.getObject("atcoder_verified_at_seconds")));
        u.setMemberType(parseMemberType(rs.getString("member_type")));
        u.setShowProblemTags(parseBooleanValue(rs.getObject("show_problem_tags"), true));
        return u;
    };

    public UserRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public User save(User user) {
        if (user.getId() == null) {
            jdbcTemplate.update(
                    "INSERT INTO users (username, email, password, role, uid, codeforces_rating, max_rating, is_online, last_online_time_seconds, avatar_url, avatar_customized, total_points, display_name, real_name, college, class_name, bio, codeforces_handle, pending_codeforces_handle, codeforces_binding_started_at_seconds, atcoder_handle, pending_atcoder_handle, atcoder_binding_token, atcoder_binding_started_at_seconds, atcoder_verified_at_seconds, member_type, show_problem_tags) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    user.getUsername(),
                    user.getEmail(),
                    user.getPassword(),
                    user.getRole() == null ? null : user.getRole().name(),
                    user.getUid(),
                    user.getCodeforcesRating(),
                    user.getMaxRating(),
                    user.getOnline(),
                    user.getLastOnlineTimeSeconds(),
                    user.getAvatarUrl(),
                    Boolean.TRUE.equals(user.getAvatarCustomized()),
                    user.getTotalPoints() == null ? 0 : user.getTotalPoints(),
                    user.getDisplayName(),
                    user.getRealName(),
                    user.getCollege(),
                    user.getClassName(),
                    user.getBio(),
                    user.getCodeforcesHandle(),
                    user.getPendingCodeforcesHandle(),
                    user.getCodeforcesBindingStartedAtSeconds(),
                    user.getAtcoderHandle(),
                    user.getPendingAtcoderHandle(),
                    user.getAtcoderBindingToken(),
                    user.getAtcoderBindingStartedAtSeconds(),
                    user.getAtcoderVerifiedAtSeconds(),
                    user.getMemberType() == null ? MemberType.REGULAR.name() : user.getMemberType().name(),
                    !Boolean.FALSE.equals(user.getShowProblemTags())
            );
            Long id = jdbcTemplate.queryForObject(
                    "SELECT id FROM users WHERE username = ?",
                    Long.class,
                    user.getUsername()
            );
            user.setId(id);
            invalidateRanking();
            return user;
        }

        jdbcTemplate.update(
                "UPDATE users SET username = ?, email = ?, password = ?, role = ?, uid = ?, codeforces_rating = ?, max_rating = ?, is_online = ?, last_online_time_seconds = ?, avatar_url = ?, avatar_customized = ?, display_name = ?, real_name = ?, college = ?, class_name = ?, bio = ?, codeforces_handle = ?, pending_codeforces_handle = ?, codeforces_binding_started_at_seconds = ?, atcoder_handle = ?, pending_atcoder_handle = ?, atcoder_binding_token = ?, atcoder_binding_started_at_seconds = ?, atcoder_verified_at_seconds = ?, member_type = ?, show_problem_tags = ? WHERE id = ?",
                user.getUsername(),
                user.getEmail(),
                user.getPassword(),
                user.getRole() == null ? null : user.getRole().name(),
                user.getUid(),
                user.getCodeforcesRating(),
                user.getMaxRating(),
                user.getOnline(),
                user.getLastOnlineTimeSeconds(),
                user.getAvatarUrl(),
                Boolean.TRUE.equals(user.getAvatarCustomized()),
                user.getDisplayName(),
                user.getRealName(),
                user.getCollege(),
                user.getClassName(),
                user.getBio(),
                user.getCodeforcesHandle(),
                user.getPendingCodeforcesHandle(),
                user.getCodeforcesBindingStartedAtSeconds(),
                user.getAtcoderHandle(),
                user.getPendingAtcoderHandle(),
                user.getAtcoderBindingToken(),
                user.getAtcoderBindingStartedAtSeconds(),
                user.getAtcoderVerifiedAtSeconds(),
                user.getMemberType() == null ? MemberType.REGULAR.name() : user.getMemberType().name(),
                !Boolean.FALSE.equals(user.getShowProblemTags()),
                user.getId()
        );
        invalidateRanking();
        return user;
    }

    public void incrementTotalPoints(Long userId, int delta) {
        jdbcTemplate.update("UPDATE users SET total_points = total_points + ? WHERE id = ?", delta, userId);
        invalidateRanking();
    }

    /** Serialize score ledger writes in a short database transaction, after external validation. */
    public void lockForCheckIn(Long userId) {
        jdbcTemplate.queryForObject("SELECT id FROM users WHERE id = ? FOR UPDATE", Long.class, userId);
    }

    /** Background CF updates must not overwrite passwords, roles, points or personal information. */
    public void updateCodeforcesRatings(Long userId, String handle, Integer rating, Integer maxRating) {
        jdbcTemplate.update(
                "UPDATE users SET codeforces_rating = ?, max_rating = ? WHERE id = ? AND codeforces_handle = ?",
                rating, maxRating, userId, handle
        );
    }

    public List<User> findAll() {
        return jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users",
                userRowMapperWithPoints
        );
    }

    public List<AdminUserDirectoryEntry> findDirectory() {
        return jdbcTemplate.query("""
                SELECT u.id, u.username, u.display_name, u.email, u.real_name, u.college, u.class_name,
                       u.role, u.member_type, u.total_points, u.avatar_url IS NOT NULL AS has_avatar,
                       NULLIF(TRIM(u.codeforces_handle), '') AS cf,
                       NULLIF(TRIM(u.atcoder_handle), '') AS ac, nc.account_id AS nc, lg.account_id AS lg,
                       nc_stats.display_name AS nc_name, lg_stats.display_name AS lg_name
                FROM users u
                LEFT JOIN user_platform_binding nc ON nc.user_id = u.id AND nc.platform = 'nowcoder'
                    AND nc.verified_at > 0
                LEFT JOIN user_platform_binding lg ON lg.user_id = u.id AND lg.platform = 'luogu'
                    AND lg.verified_at > 0
                LEFT JOIN platform_statistics_snapshot nc_stats ON nc_stats.user_id = nc.user_id
                    AND nc_stats.platform = nc.platform AND nc_stats.account_id = nc.account_id
                LEFT JOIN platform_statistics_snapshot lg_stats ON lg_stats.user_id = lg.user_id
                    AND lg_stats.platform = lg.platform AND lg_stats.account_id = lg.account_id
                ORDER BY u.id
                """, (rs, i) -> new AdminUserDirectoryEntry(
                rs.getLong("id"), rs.getString("username"), rs.getString("display_name"), rs.getString("email"),
                rs.getString("real_name"), rs.getString("college"), rs.getString("class_name"),
                parseRole(rs.getString("role")),
                "ACTIVE_TEAM".equals(rs.getString("member_type")) ? MemberType.ACTIVE_TEAM : MemberType.REGULAR,
                rs.getLong("total_points"), new AdminUserDirectoryEntry.Bindings(
                rs.getString("cf"), rs.getString("ac"), rs.getString("nc"), rs.getString("lg")),
                new AdminUserDirectoryEntry.BindingNames(rs.getString("nc_name"), rs.getString("lg_name")),
                rs.getBoolean("has_avatar")));
    }

    public Map<Long, String> findDirectoryAvatars(List<Long> ids) {
        String placeholders = String.join(", ", Collections.nCopies(ids.size(), "?"));
        return jdbcTemplate.query(
                "SELECT id, avatar_url FROM users WHERE avatar_url IS NOT NULL AND id IN (" + placeholders + ")",
                rs -> {
                    var avatars = new HashMap<Long, String>();
                    while (rs.next()) avatars.put(rs.getLong("id"), rs.getString("avatar_url"));
                    return avatars;
                }, ids.toArray());
    }

    public List<User> findByMemberType(MemberType memberType) {
        return jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users WHERE member_type = ? ORDER BY total_points DESC, id ASC",
                userRowMapperWithPoints,
                memberType.name()
        );
    }

    public Optional<User> findById(Long id) {
        List<User> users = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users WHERE id = ?",
                userRowMapperWithPoints,
                id
        );
        return users.stream().findFirst();
    }

    public Optional<User> findByUsername(String username) {
        List<User> users = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users WHERE username = ?",
                userRowMapperWithPoints,
                username
        );
        return users.stream().findFirst();
    }

    public int countAll() {
        Integer c = jdbcTemplate.queryForObject("SELECT COUNT(1) FROM users", Integer.class);
        return c == null ? 0 : c;
    }

    public int countRankedUsers() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM users WHERE role <> ?",
                Integer.class,
                UserRole.SUPER_ADMIN.name()
        );
        return count == null ? 0 : count;
    }

    public int countByRole(UserRole role) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM users WHERE role = ?",
                Integer.class,
                role.name()
        );
        return count == null ? 0 : count;
    }

    public boolean existsByUsername(String username) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM users WHERE username = ?",
                Integer.class,
                username
        );
        return count != null && count > 0;
    }

    public Optional<User> findByCodeforcesHandle(String handle) {
        if (handle == null || handle.isBlank()) {
            return Optional.empty();
        }
        List<User> users = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users WHERE LOWER(codeforces_handle) = LOWER(?)",
                userRowMapperWithPoints,
                handle.trim()
        );
        return users.stream().findFirst();
    }

    public Optional<User> findByAtcoderHandle(String handle) {
        if (handle == null || handle.isBlank()) {
            return Optional.empty();
        }
        List<User> users = jdbcTemplate.query(
                "SELECT " + SELECT_COLUMNS + " FROM users WHERE LOWER(atcoder_handle) = LOWER(?)",
                userRowMapperWithPoints,
                handle.trim()
        );
        return users.stream().findFirst();
    }

    public int countTotal() {
        Integer c = jdbcTemplate.queryForObject("SELECT COUNT(1) FROM users", Integer.class);
        return c == null ? 0 : c;
    }

    private RowMapper<LeaderboardItem> leaderboardRowMapper() {
        return (rs, rowNum) -> {
            LeaderboardItem it = new LeaderboardItem();
            it.setUserId(rs.getLong("id"));
            it.setUsername(rs.getString("username"));
            it.setDisplayName(rs.getString("display_name"));
            it.setMemberType(parseMemberType(rs.getString("member_type")));
            it.setAvatarUrl(rs.getString("avatar_url"));
            it.setTotalPoints(rs.getInt("total_points"));
            // checked_at 使用 ISO 字符串存储，按字符串读取后统一解析。
            String tsStr = rs.getString("last_checkin_at");
            if (tsStr != null && !tsStr.isEmpty()) {
                // Truncate nanoseconds to milliseconds for OffsetDateTime parsing
                String cleaned = tsStr.replaceAll("(\\.\\d{3})\\d*", "$1");
                it.setLastCheckinAt(java.time.OffsetDateTime.parse(cleaned).toLocalDateTime());
            }
            return it;
        };
    }

    public List<LeaderboardItem> findTopByTotalPoints(int limit) {
        return findTopByTotalPoints(limit, 0);
    }

    public List<LeaderboardItem> findTopByTotalPoints(int limit, int offset) {
        // Materialize the small ranking page before loading potentially large uploaded avatars.
        // LIMIT keeps MySQL from merging this derived table back into the outer query.
        String sql = """
                SELECT u.id, u.username, u.display_name, u.member_type, u.avatar_url, ranked.total_points,
                       ranked.last_checkin_at
                FROM (
                    SELECT u.id, u.total_points,
                           (SELECT MAX(checked_at) FROM user_daily_status uds
                            WHERE uds.user_id = u.id) AS last_checkin_at
                    FROM users u WHERE u.role <> ?
                    ORDER BY u.total_points DESC, last_checkin_at DESC, u.id ASC
                    LIMIT ? OFFSET ?
                ) ranked
                INNER JOIN users u ON u.id = ranked.id
                ORDER BY ranked.total_points DESC, ranked.last_checkin_at DESC, ranked.id ASC
                """;
        return jdbcTemplate.query(
                sql,
                leaderboardRowMapper(),
                UserRole.SUPER_ADMIN.name(),
                limit,
                offset
        );
    }

    private UserRole parseRole(String roleText) {
        if (roleText == null || roleText.isBlank()) {
            return null;
        }
        return UserRole.valueOf(roleText);
    }

    private Boolean parseOnline(Object rawValue) {
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Boolean value) {
            return value;
        }
        if (rawValue instanceof Number value) {
            return value.intValue() != 0;
        }
        return Boolean.parseBoolean(rawValue.toString());
    }

    public void updateRole(Long userId, String newRole) {
        jdbcTemplate.update("UPDATE users SET role = ? WHERE id = ?", newRole, userId);
        invalidateRanking();
    }

    public void updateSchoolProfile(Long userId, String realName, String college, String className) {
        // Missing fields keep their current value; an explicit blank clears the field.
        jdbcTemplate.update("""
                UPDATE users SET real_name = NULLIF(COALESCE(?, real_name), ''),
                                 college = NULLIF(COALESCE(?, college), ''),
                                 class_name = NULLIF(COALESCE(?, class_name), '')
                WHERE id = ?
                """, realName == null ? null : realName.strip(),
                college == null ? null : college.strip(), className == null ? null : className.strip(), userId);
        invalidateRanking();
    }

    public void updateMemberType(Long userId, MemberType memberType) {
        jdbcTemplate.update("UPDATE users SET member_type = ? WHERE id = ?", memberType.name(), userId);
        invalidateRanking();
    }

    public void insertRoleChangeLog(Long targetUserId, Long changedBy, String fromRole, String toRole) {
        jdbcTemplate.update(
                "INSERT INTO role_change_log (target_user_id, changed_by, from_role, to_role, changed_at) VALUES (?, ?, ?, ?, ?)",
                targetUserId, changedBy, fromRole, toRole, java.time.LocalDateTime.now().toString()
        );
    }

    private Long parseLongValue(Object rawValue) {
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Number value) {
            return value.longValue();
        }
        return Long.parseLong(rawValue.toString());
    }

    private MemberType parseMemberType(String memberTypeText) {
        if (memberTypeText == null || memberTypeText.isBlank()) {
            return MemberType.REGULAR;
        }
        try {
            return MemberType.valueOf(memberTypeText);
        } catch (IllegalArgumentException ignored) {
            return MemberType.REGULAR;
        }
    }

    private Boolean parseBooleanValue(Object rawValue, boolean defaultValue) {
        if (rawValue == null) {
            return defaultValue;
        }
        if (rawValue instanceof Boolean value) {
            return value;
        }
        if (rawValue instanceof Number value) {
            return value.intValue() != 0;
        }
        return Boolean.parseBoolean(rawValue.toString());
    }
}
