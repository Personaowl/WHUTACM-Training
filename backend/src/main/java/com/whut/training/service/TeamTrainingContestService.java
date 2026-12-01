package com.whut.training.service;

import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.entity.User;
import com.whut.training.domain.enums.UserRole;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.TeamTrainingContestRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.regex.Pattern;

@Service
public class TeamTrainingContestService {
    private static final int PAGE_SIZE = 20;
    private static final String CF_ORIGIN = "https://codeforces.com";
    private static final Pattern CONTEST_PATH =
            Pattern.compile("/(?:contests?|gym|group/[A-Za-z0-9]+/contest)/([1-9][0-9]{0,17})/?");
    private static final Pattern INVITATION_PATH = Pattern.compile("/contestInvitation/[A-Za-z0-9_-]{1,256}/?");
    private final TeamTrainingContestRepository repository;

    public TeamTrainingContestService(TeamTrainingContestRepository repository) {
        this.repository = repository;
    }

    public TeamTrainingContest.Page list(User user, int requestedPage) {
        requireUser(user);
        if (requestedPage < 1) throw new BusinessException(400, "页码必须大于 0");
        int totalPages = Math.max(1, (int) ((repository.count() + PAGE_SIZE - 1L) / PAGE_SIZE));
        int page = Math.min(requestedPage, totalPages);
        return new TeamTrainingContest.Page(repository.list(PAGE_SIZE, ((long) page - 1) * PAGE_SIZE), page, totalPages);
    }

    public void save(User admin, Long id, TeamTrainingContest.Draft draft) {
        requireAdmin(admin);
        String contestPath = codeforcesPath(draft.contestUrl(), false);
        var matcher = CONTEST_PATH.matcher(contestPath);
        if (!matcher.matches()) throw invalidLink(false);
        String invitationPath = codeforcesPath(draft.invitationUrl(), true);
        if (!INVITATION_PATH.matcher(invitationPath).matches()) throw invalidLink(true);
        var contest = new TeamTrainingContest(id == null ? 0 : id, matcher.group(1), draft.title().strip(),
                CF_ORIGIN + contestPath, CF_ORIGIN + invitationPath);
        try {
            if (id == null) repository.insert(contest);
            else {
                var previous = requireContest(admin, id, false);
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

    TeamTrainingContest requireContest(User user, long id, boolean lock) {
        requireUser(user);
        return repository.find(id, lock)
                .orElseThrow(TeamTrainingContestService::missing);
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
