package com.whut.training.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.TeamTrainingResources;
import com.whut.training.domain.dto.TeamTrainingResources.ParticipantType;
import com.whut.training.domain.dto.TeamTrainingResources.Practice;
import com.whut.training.domain.dto.TeamTrainingResources.PracticeStatus;
import com.whut.training.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Component
public class CodeforcesTrainingStandingsClient {
    private static final String STANDINGS = "contest.standings";
    private static final String SUBMISSIONS = "contest.status";
    private static final String API = "https://codeforces.com/api/";
    private static final int PRACTICE_PAGE_SIZE = 500;
    private static final int PRACTICE_MAX_PAGES = 2;
    private static final long PRACTICE_BUDGET_MS = 10_000;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final SecureRandom random = new SecureRandom();
    private final CodeforcesRequestCoordinator coordinator;
    private final ObjectMapper mapper;
    private final String key;
    private final String secret;

    public CodeforcesTrainingStandingsClient(CodeforcesRequestCoordinator coordinator, ObjectMapper mapper,
            @Value("${CF_TRAINING_API_KEY:}") String key, @Value("${CF_TRAINING_API_SECRET:}") String secret) {
        this.coordinator = coordinator;
        this.mapper = mapper;
        this.key = key.strip();
        this.secret = secret.strip();
    }

    public boolean configured() {
        return key.matches("[A-Za-z0-9_-]{1,256}") && !secret.isBlank();
    }

    public TeamTrainingResources.Standings fetch(String contestId, Set<String> eligibleHandles) {
        if (!configured()) throw new BusinessException(503, "尚未配置组织者的 Codeforces API 凭据");
        if (!contestId.matches("[1-9][0-9]{0,17}")) throw invalidResponse();
        JsonNode root;
        try {
            root = request(STANDINGS, "contestId=" + contestId + "&showUnofficial=true",
                    CodeforcesRequestCoordinator.Priority.NORMAL, Long.MAX_VALUE, 10_000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "Codeforces 同步已中断，请稍后重试");
        } catch (Exception e) {
            // HTTP exceptions can contain the signed URL. Never log or relay them.
            throw new BusinessException(502, "暂时无法连接 Codeforces 或榜单响应过大，请稍后重试");
        }
        return parse(root, contestId, eligibleHandles, Instant.now().getEpochSecond());
    }

    public Practice fetchPractice(String contestId, TeamTrainingResources.Standings standings) {
        if (!configured() || !contestId.matches("[1-9][0-9]{0,17}") || standings.endTimeSeconds() == null) {
            return Practice.empty(PracticeStatus.UNAVAILABLE);
        }
        var handles = new HashSet<String>();
        standings.rows().forEach(row -> row.handles().forEach(handle -> handles.add(normalized(handle))));
        if (handles.isEmpty()) return Practice.empty(PracticeStatus.COMPLETE);
        var indices = new HashSet<String>();
        standings.problems().forEach(problem -> indices.add(problem.index()));
        var solved = new HashMap<String, Set<String>>();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PRACTICE_BUDGET_MS);
        var status = PracticeStatus.PARTIAL;
        int pagesRead = 0;
        for (int page = 0; page < PRACTICE_MAX_PAGES; page++) {
            long remaining = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
            if (remaining <= 0) break;
            try {
                int from = page * PRACTICE_PAGE_SIZE + 1;
                var root = request(SUBMISSIONS, "contestId=" + contestId + "&count=" + PRACTICE_PAGE_SIZE + "&from=" + from,
                        CodeforcesRequestCoordinator.Priority.BACKGROUND, remaining, Math.min(remaining, 5_500));
                if (root == null || !"OK".equals(root.path("status").asText()) || !root.path("result").isArray()) break;
                var submissions = root.path("result");
                if (submissions.size() > PRACTICE_PAGE_SIZE) break;
                collectPractice(submissions, contestId, standings.endTimeSeconds(), handles, indices, solved);
                pagesRead++;
                if (submissions.size() < PRACTICE_PAGE_SIZE) {
                    status = PracticeStatus.COMPLETE;
                    break;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(503, "同步已中断，请稍后重试");
            } catch (IOException | RuntimeException ignored) {
                // Supplemental sync must not discard standings or expose signed URLs.
                break;
            }
        }
        var result = new HashMap<String, List<String>>();
        solved.forEach((handle, solvedIndices) -> result.put(handle, solvedIndices.stream().sorted().toList()));
        return new Practice(pagesRead == 0 ? PracticeStatus.UNAVAILABLE : status, Map.copyOf(result));
    }

    static void collectPractice(JsonNode submissions, String contestId, long endTimeSeconds, Set<String> handles,
                                Set<String> indices, Map<String, Set<String>> solved) {
        for (var submission : submissions) {
            var party = submission.path("author");
            var problem = submission.path("problem");
            String index = problem.path("index").asText();
            var submittedAt = submission.path("creationTimeSeconds");
            String sourceContest = submission.path("contestId").asText(party.path("contestId").asText(problem.path("contestId").asText()));
            if (!contestId.equals(sourceContest) || !indices.contains(index) || !submittedAt.isIntegralNumber()
                    || !submittedAt.canConvertToLong() || submittedAt.longValue() < endTimeSeconds
                    || !"OK".equals(submission.path("verdict").asText())
                    || !"PRACTICE".equals(party.path("participantType").asText()) || party.path("ghost").asBoolean()) continue;
            for (var member : party.path("members")) {
                String handle = normalized(member.path("handle").asText());
                if (handles.contains(handle)) solved.computeIfAbsent(handle, ignored -> new HashSet<>()).add(index);
            }
        }
    }

    private JsonNode request(String method, String parameters, CodeforcesRequestCoordinator.Priority priority,
                             long waitMillis, long responseMillis) throws IOException, InterruptedException {
        return coordinator.execute(priority, waitMillis, () -> {
            byte[] nonceBytes = new byte[3];
            random.nextBytes(nonceBytes);
            String query = sign(method, key, secret, parameters, Instant.now().getEpochSecond(), HexFormat.of().formatHex(nonceBytes));
            var request = HttpRequest.newBuilder(URI.create(API + method + "?" + query))
                    .timeout(Duration.ofMillis(responseMillis)).GET().build();
            var pending = client.sendAsync(request, ignored -> new PublicProfileVerifier.LimitedBody(2 * 1024 * 1024));
            try {
                var response = pending.get(responseMillis, TimeUnit.MILLISECONDS);
                return response.statusCode() == 200 ? mapper.readTree(response.body()) : null;
            } finally {
                pending.cancel(true);
            }
        });
    }

    static String signedQuery(String key, String secret, String contestId, long time, String nonce) {
        return sign(STANDINGS, key, secret, "contestId=" + contestId + "&showUnofficial=true", time, nonce);
    }

    static String sign(String method, String key, String secret, String parameters, long time, String nonce) {
        // Ordered by parameter name, with apiSig excluded from the signed text.
        String query = "apiKey=" + key + "&" + parameters + "&time=" + time;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-512").digest(
                    (nonce + "/" + method + "?" + query + "#" + secret).getBytes(StandardCharsets.UTF_8));
            return query + "&apiSig=" + nonce + HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-512 unavailable", e);
        }
    }

    static TeamTrainingResources.Standings parse(JsonNode root, String contestId, Set<String> eligibleHandles, long now) {
        if (root == null || !"OK".equals(root.path("status").asText())) {
            throw new BusinessException(502, "Codeforces 未返回榜单，请检查凭据和赛事查看权限，或稍后重试");
        }
        var result = root.path("result");
        var contest = result.path("contest");
        if (!contestId.equals(contest.path("id").asText())) throw invalidResponse();
        if (!"FINISHED".equals(contest.path("phase").asText())) {
            throw new BusinessException(409, "比赛尚未结束，请赛后同步");
        }
        var problemsNode = result.path("problems");
        var rowsNode = result.path("rows");
        if (!problemsNode.isArray() || problemsNode.isEmpty() || problemsNode.size() > 100 || !rowsNode.isArray()) {
            throw invalidResponse();
        }
        var problems = new ArrayList<TeamTrainingResources.Problem>();
        for (var problem : problemsNode) {
            String index = problem.path("index").asText();
            String name = problem.path("name").asText();
            if (index.isBlank() || index.length() > 24 || name.isBlank() || name.length() > 240) throw invalidResponse();
            problems.add(new TeamTrainingResources.Problem(index, name));
        }
        var rows = new ArrayList<TeamTrainingResources.Row>();
        String contestType = contest.path("type").asText("UNKNOWN");
        var frozen = contest.path("frozen");
        for (var row : rowsNode) {
            var party = row.path("party");
            var type = switch (party.path("participantType").asText()) {
                case "CONTESTANT" -> ParticipantType.CONTESTANT;
                case "OUT_OF_COMPETITION" -> ParticipantType.OUT_OF_COMPETITION;
                case "VIRTUAL" -> ParticipantType.VIRTUAL;
                default -> null;
            };
            if (type == null || party.path("ghost").asBoolean(false)) continue;
            var members = party.path("members");
            if (!members.isArray() || members.isEmpty()) throw invalidResponse();
            var handles = new ArrayList<String>();
            for (var member : members) {
                String handle = member.path("handle").asText();
                if (eligibleHandles.contains(normalized(handle))) handles.add(handle);
            }
            if (handles.isEmpty()) continue;
            Integer rank = integer(row.path("rank"));
            var problemResults = row.path("problemResults");
            if ((type == ParticipantType.CONTESTANT && (rank == null || rank < 1))
                    || !problemResults.isArray() || problemResults.size() != problems.size()) throw invalidResponse();
            var problemPoints = new ArrayList<Double>();
            var details = new ArrayList<TeamTrainingResources.ProblemResult>();
            for (var problemResult : problemResults) {
                problemPoints.add(points(problemResult));
                if ("ICPC".equals(contestType)) details.add(new TeamTrainingResources.ProblemResult(
                        integer(problemResult.path("rejectedAttemptCount")),
                        integer(problemResult.path("bestSubmissionTimeSeconds")), "FINAL".equals(problemResult.path("type").asText())));
            }
            rows.add(new TeamTrainingResources.Row(rank != null && rank > 0 ? rank : null, points(row), List.copyOf(handles),
                    List.copyOf(problemPoints), type, integer(row.path("penalty")), List.copyOf(details)));
        }
        // Keep the source order; ranks and penalty are never recalculated locally.
        return new TeamTrainingResources.Standings(now, List.copyOf(problems), List.copyOf(rows),
                contestType, frozen.isBoolean() ? frozen.booleanValue() : null, contestEnd(contest));
    }

    private static Long contestEnd(JsonNode contest) {
        var start = contest.path("startTimeSeconds");
        Integer duration = integer(contest.path("durationSeconds"));
        if (!start.isIntegralNumber() || !start.canConvertToLong() || start.longValue() <= 0 || duration == null
                || duration <= 0 || start.longValue() > Long.MAX_VALUE - duration) return null;
        return start.longValue() + duration;
    }

    private static String normalized(String handle) {
        return handle.strip().toLowerCase(Locale.ROOT);
    }

    private static Integer integer(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt() ? node.intValue() : null;
    }

    private static double points(JsonNode node) {
        var points = node.path("points");
        if (!points.isNumber() || !Double.isFinite(points.asDouble())) throw invalidResponse();
        return points.asDouble();
    }

    private static BusinessException invalidResponse() {
        return new BusinessException(502, "Codeforces 榜单格式不符合预期，未更新已有成绩");
    }
}
