package com.whut.training.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.TeamTrainingAttendance;
import com.whut.training.domain.dto.TeamTrainingAttendance.Status;
import com.whut.training.domain.dto.TeamTrainingContest;
import com.whut.training.domain.dto.TeamTrainingResources;
import com.whut.training.domain.entity.User;
import com.whut.training.exception.BusinessException;
import com.whut.training.repository.TeamTrainingResourcesRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

@Service
public class TeamTrainingResourcesService {
    private static final int MAX_FILE_BYTES = 900 * 1024;
    private static final int MAX_FILES = 20;
    private final TeamTrainingContestService contests;
    private final TeamTrainingResourcesRepository repository;
    private final CodeforcesTrainingStandingsClient client;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;
    private final AtomicBoolean syncing = new AtomicBoolean();

    public TeamTrainingResourcesService(TeamTrainingContestService contests, TeamTrainingResourcesRepository repository,
            CodeforcesTrainingStandingsClient client, ObjectMapper mapper, TransactionTemplate transaction) {
        this.contests = contests;
        this.repository = repository;
        this.client = client;
        this.mapper = mapper;
        this.transaction = transaction;
    }

    public TeamTrainingResources read(User user, long contestId) {
        var contest = contests.requireVisible(user, contestId, false);
        var snapshot = repository.findStandings(contestId).map(this::decode).orElse(null);
        var memberNames = new HashMap<String, String>();
        TeamTrainingResources.Standings standings = null;
        if (snapshot != null) {
            var eligible = new HashMap<String, String>();
            repository.findEligibleMembers(contest.teamOnly())
                    .forEach(member -> eligible.putIfAbsent(handleKey(member.handle()), member.name()));
            var rows = snapshot.rows().stream().map(row -> {
                var handles = row.handles().stream().filter(handle -> eligible.containsKey(handleKey(handle))).toList();
                handles.forEach(handle -> memberNames.put(handle, eligible.get(handleKey(handle))));
                return new TeamTrainingResources.Row(row.rank(), row.points(), handles, row.problemPoints());
            }).filter(row -> !row.handles().isEmpty()).toList();
            standings = new TeamTrainingResources.Standings(snapshot.syncedAtSeconds(), snapshot.problems(), rows);
        }
        boolean admin = TeamTrainingContestService.isAdmin(user);
        var files = repository.listFiles(contestId).stream().map(file -> new TeamTrainingResources.Editorial(
                file.id(), file.name(), file.size(), file.uploadedAt(), file.uploader(), admin)).toList();
        return new TeamTrainingResources(standings, Map.copyOf(memberNames), files, admin && client.configured());
    }

    public TeamTrainingAttendance attendance(User user, long contestId) {
        TeamTrainingContestService.requireAdmin(user);
        contests.requireVisible(user, contestId, false);
        var snapshot = repository.findStandings(contestId).map(this::decode).orElse(null);
        var results = new HashMap<String, TeamTrainingResources.Row>();
        if (snapshot != null) snapshot.rows().forEach(row ->
                row.handles().forEach(handle -> results.putIfAbsent(handleKey(handle), row)));
        var entries = repository.findActiveMembers().stream().map(member -> {
            String handle = member.handle();
            var row = handle != null ? results.get(handleKey(handle)) : null;
            Integer scored = row == null ? null : (int) row.problemPoints().stream().filter(points -> points > 0).count();
            Status status;
            if (handle == null) status = Status.NOT_BOUND;
            else if (snapshot == null) status = Status.NOT_SYNCED;
            else if (row != null) status = scored > 0 ? Status.COMPLETED : Status.NO_POINTS;
            else if (snapshot.coveredHandles() == null || !snapshot.coveredHandles().contains(handleKey(handle))) {
                status = Status.NOT_COVERED;
            } else status = Status.NO_RECORD;
            return new TeamTrainingAttendance.Entry(member.id(), member.name(), member.realName(), handle,
                    status, row == null ? null : row.rank(), row == null ? null : row.points(), scored);
        }).sorted(Comparator.comparing(TeamTrainingAttendance.Entry::rank, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingLong(TeamTrainingAttendance.Entry::userId)).toList();
        return new TeamTrainingAttendance(snapshot == null ? null : snapshot.syncedAtSeconds(), entries);
    }

    public void sync(User user, long contestId) {
        TeamTrainingContestService.requireAdmin(user);
        var contest = contests.requireVisible(user, contestId, false);
        if (!syncing.compareAndSet(false, true)) throw new BusinessException(409, "正在同步另一场训练赛，请稍后重试");
        try {
            // Keep external network work outside of the database transaction.
            var handles = eligibleHandles(contest);
            saveStandings(user, contest, client.fetch(contest.contestId(), handles), handles);
        } finally {
            syncing.set(false);
        }
    }

    public void importStandings(User user, long contestId, MultipartFile file) {
        TeamTrainingContestService.requireAdmin(user);
        var contest = contests.requireVisible(user, contestId, false);
        if (!syncing.compareAndSet(false, true)) throw new BusinessException(409, "正在更新另一场训练赛，请稍后重试");
        try {
            var handles = eligibleHandles(contest);
            var parsed = CodeforcesTrainingStandingsClient.parse(mapper.readTree(readFileBytes(file)),
                    contest.contestId(), handles, Instant.now().getEpochSecond());
            saveStandings(user, contest, parsed, handles);
        } catch (IOException e) {
            throw new BusinessException(400, "无法解析 Codeforces 榜单 JSON");
        } catch (BusinessException e) {
            if (e.getCode() == 502) throw new BusinessException(400, "榜单 JSON 不符合预期或比赛编号不匹配，未更新成绩");
            throw e;
        } finally {
            syncing.set(false);
        }
    }

    private Set<String> eligibleHandles(TeamTrainingContest contest) {
        return repository.findEligibleMembers(contest.teamOnly()).stream()
                .map(member -> handleKey(member.handle())).collect(Collectors.toUnmodifiableSet());
    }

    private static String handleKey(String handle) {
        return handle.strip().toLowerCase(Locale.ROOT);
    }

    private void saveStandings(User user, TeamTrainingContest contest, TeamTrainingResources.Standings standings,
                               Set<String> coveredHandles) {
        try {
            String payload = mapper.writeValueAsString(new StoredStandings(standings.syncedAtSeconds(),
                    standings.problems(), standings.rows(), coveredHandles));
            transaction.executeWithoutResult(ignored -> {
                var current = contests.requireVisible(user, contest.id(), true);
                if (current.teamOnly() != contest.teamOnly()) {
                    throw new BusinessException(409, "赛事可见范围已修改，请重新同步");
                }
                repository.saveStandings(contest.id(), standings.syncedAtSeconds(), payload);
            });
        } catch (JsonProcessingException e) {
            throw new BusinessException(500, "无法保存本次成绩");
        }
    }

    @Transactional
    public void upload(User user, long contestId, MultipartFile file) {
        TeamTrainingContestService.requireAdmin(user);
        contests.requireVisible(user, contestId, true);
        String name = file.getOriginalFilename();
        if (name == null || name.length() > 120 || name.startsWith(".") || !name.equals(name.strip())
                || name.codePoints().anyMatch(cp -> Character.isISOControl(cp)
                || Character.getType(cp) == Character.FORMAT || "/\\:*?\"<>|".indexOf(cp) >= 0)) {
            throw new BusinessException(400, "文件名无效，请使用不含路径和特殊符号的文件名");
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".pdf") && !lower.endsWith(".md") && !lower.endsWith(".txt")) {
            throw new BusinessException(400, "只支持 PDF、Markdown 和 TXT");
        }
        try {
            byte[] bytes = readFileBytes(file);
            validateContent(lower, bytes);
            if (repository.countFiles(contestId) >= MAX_FILES) throw new BusinessException(409, "本场题解已达 20 份上限");
            repository.insertFile(contestId, user.getId(), name, bytes, Instant.now().getEpochSecond());
        } catch (IOException e) {
            throw new BusinessException(400, "无法读取题解，请确认文件后重试");
        }
    }

    public TeamTrainingResourcesRepository.FileContent download(User user, long contestId, long fileId) {
        contests.requireVisible(user, contestId, false);
        return repository.readFile(contestId, fileId)
                .orElseThrow(() -> new BusinessException(404, "题解不存在或已移除"));
    }

    @Transactional
    public void remove(User user, long contestId, long fileId) {
        TeamTrainingContestService.requireAdmin(user);
        contests.requireVisible(user, contestId, true);
        if (!repository.deleteFile(contestId, fileId)) {
            throw new BusinessException(404, "题解不存在或已移除");
        }
    }

    private StoredStandings decode(String payload) {
        try {
            return mapper.readValue(payload, StoredStandings.class);
        } catch (JsonProcessingException e) {
            throw new BusinessException(500, "保存的成绩无法读取，请联系管理员重新同步");
        }
    }

    // Snapshots saved before coverage tracking have null coveredHandles.
    private record StoredStandings(long syncedAtSeconds, List<TeamTrainingResources.Problem> problems,
                                  List<TeamTrainingResources.Row> rows, Set<String> coveredHandles) {}

    private static void validateContent(String lowerName, byte[] bytes) throws IOException {
        if (lowerName.endsWith(".pdf")) {
            if (bytes.length < 8 || !"%PDF-".equals(new String(bytes, 0, 5, StandardCharsets.US_ASCII))) {
                throw new BusinessException(400, "文件不是有效的 PDF 格式");
            }
        } else {
            var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
            if (text.chars().anyMatch(cp -> Character.isISOControl(cp) && cp != '\r' && cp != '\n' && cp != '\t')) {
                throw new BusinessException(400, "Markdown 和 TXT 需要使用 UTF-8 文本");
            }
        }
    }

    private static byte[] readFileBytes(MultipartFile file) throws IOException {
        if (file.isEmpty()) throw new BusinessException(400, "请选择非空文件");
        if (file.getSize() > MAX_FILE_BYTES) throw fileTooLarge();
        try (var input = file.getInputStream()) {
            byte[] bytes = input.readNBytes(MAX_FILE_BYTES + 1);
            if (bytes.length > MAX_FILE_BYTES) throw fileTooLarge();
            if (bytes.length == 0) throw new BusinessException(400, "请选择非空文件");
            return bytes;
        }
    }

    private static BusinessException fileTooLarge() {
        return new BusinessException(413, "单个文件不能超过 900 KiB");
    }
}
