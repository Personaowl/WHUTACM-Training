package com.whut.training.service;

import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.MemberType;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.TeamTrainingContestRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

@Service
public class TeamTrainingContestService {
    private static final int PAGE_SIZE = 20;
    private static final String CF_ORIGIN = "https://codeforces.com";
    private static final ZoneId SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final Pattern CONTEST_PATH =
            Pattern.compile("/(?:contests?|gym|group/[A-Za-z0-9]+/contest)/([1-9][0-9]{0,17})/?");
    private static final Pattern INVITATION_PATH = Pattern.compile("/contestInvitation/[A-Za-z0-9_-]{1,256}/?");
    private static final Pattern LOCAL_MINUTE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}");
    private final TeamTrainingContestRepository repository;

    public TeamTrainingContestService(TeamTrainingContestRepository repository) {
        this.repository = repository;
    }

    public TeamTrainingContest.Page list(User user, int requestedPage) {
        requireUser(user);
        if (requestedPage < 1) throw new BusinessException(400, "页码必须大于 0");
        boolean canReadTeamOnly = canReadTeamOnly(user);
        int totalPages = Math.max(1, (int) ((repository.countVisible(canReadTeamOnly) + PAGE_SIZE - 1L) / PAGE_SIZE));
        int page = Math.min(requestedPage, totalPages);
        return new TeamTrainingContest.Page(repository.listVisible(canReadTeamOnly, PAGE_SIZE,
                ((long) page - 1) * PAGE_SIZE), page, totalPages);
    }

    public void save(User admin, Long id, TeamTrainingContest.Draft draft) {
        requireAdmin(admin);
        String contestPath = codeforcesPath(draft.contestUrl(), false);
        var matcher = CONTEST_PATH.matcher(contestPath);
        if (!matcher.matches()) throw invalidLink(false);
        String invitationPath = codeforcesPath(draft.invitationUrl(), true);
        if (!INVITATION_PATH.matcher(invitationPath).matches()) throw invalidLink(true);
        Long startsAt = parseStartsAt(draft.startsAt());
        var contest = new TeamTrainingContest(id == null ? 0 : id, matcher.group(1), draft.title().strip(),
                CF_ORIGIN + contestPath, CF_ORIGIN + invitationPath, startsAt,
                draft.note() == null ? null : draft.note().strip(), !Boolean.FALSE.equals(draft.teamOnly()));
        try {
            if (id == null) repository.insert(contest);
            else {
                var previous = requireVisible(admin, id, false);
                if (!previous.contestId().equals(contest.contestId())) {
                    throw new BusinessException(400, "不能更换比赛编号，请为另一场比赛创建新记录");
                }
                if (!repository.update(contest)) throw missing();
            }
        } catch (DuplicateKeyException e) {
            throw new BusinessException(409, "这场 Codeforces 比赛已发布，请编辑原记录");
        }
    }

    public void delete(User admin, long id) {
        requireAdmin(admin);
        if (!repository.delete(id)) throw missing();
    }

    TeamTrainingContest requireVisible(User user, long id, boolean lock) {
        requireUser(user);
        return repository.findVisible(id, canReadTeamOnly(user), lock)
                .orElseThrow(TeamTrainingContestService::missing);
    }

    private static boolean canReadTeamOnly(User user) {
        return isAdmin(user) || user.getMemberType() == MemberType.ACTIVE_TEAM;
    }

    // Store canonical navigation links only; the server never requests these URLs.
    private static String codeforcesPath(String input, boolean invitation) {
        try {
            var uri = URI.create(input.strip());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null || uri.getPort() != -1
                    || !("codeforces.com".equalsIgnoreCase(uri.getHost()) || "www.codeforces.com".equalsIgnoreCase(uri.getHost()))
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                throw invalidLink(invitation);
            }
            String path = uri.getRawPath();
            if (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            return path;
        } catch (IllegalArgumentException e) {
            throw invalidLink(invitation);
        }
    }

    private static Long parseStartsAt(String value) {
        if (value == null || value.isBlank()) return null;
        if (LOCAL_MINUTE.matcher(value).matches()) {
            try {
                return LocalDateTime.parse(value).atZone(SHANGHAI).toEpochSecond();
            } catch (DateTimeParseException ignored) {
                // Report a stable validation error without echoing submitted values.
            }
        }
        throw new BusinessException(400, "开赛时间格式不正确，请填写北京时间");
    }

    private static BusinessException invalidLink(boolean invitation) {
        return new BusinessException(400, invitation ? "请填写有效的 Codeforces HTTPS 邀请链接"
                : "请填写有效的 Codeforces HTTPS 比赛链接");
    }

    private static BusinessException missing() {
        return new BusinessException(404, "训练赛不存在或已删除");
    }

    private static void requireUser(User user) {
        if (user == null) throw new BusinessException(401, "请先登录");
    }

    static void requireAdmin(User user) {
        requireUser(user);
        if (!isAdmin(user)) throw new BusinessException(403, "仅管理员可以管理训练赛");
    }

    static boolean isAdmin(User user) {
        return user.getRole() == UserRole.ADMIN || user.getRole() == UserRole.SUPER_ADMIN;
    }
}
