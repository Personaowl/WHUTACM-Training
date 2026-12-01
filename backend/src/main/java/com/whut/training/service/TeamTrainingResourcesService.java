package com.whut.training.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.util.Locale;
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
        contests.requireVisible(user, contestId, false);
        var standings = repository.findStandings(contestId).map(this::decode).orElse(null);
        var files = repository.listFiles(contestId).stream().map(file -> new TeamTrainingResources.Editorial(
                file.id(), file.name(), file.size(), file.uploadedAt(), file.uploader(),
                TeamTrainingContestService.isAdmin(user) || file.uploaderId() == user.getId())).toList();
        return new TeamTrainingResources(standings, files, TeamTrainingContestService.isAdmin(user) && client.configured());
    }

    public void sync(User user, long contestId) {
        TeamTrainingContestService.requireAdmin(user);
        var contest = contests.requireVisible(user, contestId, false);
        if (!syncing.compareAndSet(false, true)) throw new BusinessException(409, "正在同步另一场训练赛，请稍后重试");
        try {
            // Keep external network work outside of the database transaction.
            saveStandings(user, contest, client.fetch(contest.contestId(), eligibleHandles(contest)));
        } finally {
            syncing.set(false);
        }
    }

    public void importStandings(User user, long contestId, MultipartFile file) {
        TeamTrainingContestService.requireAdmin(user);
        var contest = contests.requireVisible(user, contestId, false);
        if (!syncing.compareAndSet(false, true)) throw new BusinessException(409, "正在更新另一场训练赛，请稍后重试");
        try {
            var parsed = CodeforcesTrainingStandingsClient.parse(mapper.readTree(readFileBytes(file)),
                    contest.contestId(), eligibleHandles(contest), Instant.now().getEpochSecond());
            saveStandings(user, contest, parsed);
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
        return repository.findEligibleHandles(contest.teamOnly()).stream()
                .map(handle -> handle.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    private void saveStandings(User user, TeamTrainingContest contest, TeamTrainingResources.Standings standings) {
        try {
            String payload = mapper.writeValueAsString(standings);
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
        contests.requireVisible(user, contestId, true);
        if (!repository.deleteFile(contestId, fileId, user.getId(), TeamTrainingContestService.isAdmin(user))) {
            throw new BusinessException(404, "题解不存在或你无权移除");
        }
    }

    private TeamTrainingResources.Standings decode(String payload) {
        try {
            return mapper.readValue(payload, TeamTrainingResources.Standings.class);
        } catch (JsonProcessingException e) {
            throw new BusinessException(500, "保存的成绩无法读取，请联系管理员重新同步");
        }
    }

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
