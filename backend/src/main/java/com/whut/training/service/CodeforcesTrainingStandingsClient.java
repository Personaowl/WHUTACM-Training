package com.whut.training.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.TeamTrainingResources;
import com.whut.training.domain.dto.TeamTrainingResources.ParticipantType;
import com.whut.training.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;

@Component
public class CodeforcesTrainingStandingsClient {
    private static final String METHOD = "contest.standings";
    private static final String API = "https://codeforces.com/api/";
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
            root = coordinator.execute(CodeforcesRequestCoordinator.Priority.NORMAL, () -> {
                byte[] nonceBytes = new byte[3];
                random.nextBytes(nonceBytes);
                String nonce = HexFormat.of().formatHex(nonceBytes);
                String query = signedQuery(key, secret, contestId, Instant.now().getEpochSecond(), nonce);
                var request = HttpRequest.newBuilder(URI.create(API + METHOD + "?" + query))
                        .timeout(Duration.ofSeconds(10)).GET().build();
                var pending = client.sendAsync(request, ignored -> new PublicProfileVerifier.LimitedBody(2 * 1024 * 1024));
                try {
                    var response = pending.get(10, TimeUnit.SECONDS);
                    if (response.statusCode() != 200) return null;
                    return mapper.readTree(response.body());
                } finally {
                    pending.cancel(true);
                }
            });
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(503, "Codeforces 同步已中断，请稍后重试");
        } catch (Exception e) {
            // HTTP exceptions can contain the signed URL. Never log or relay them.
            throw new BusinessException(502, "暂时无法连接 Codeforces 或榜单响应过大，请稍后重试");
        }
        return parse(root, contestId, eligibleHandles, Instant.now().getEpochSecond());
    }

    static String signedQuery(String key, String secret, String contestId, long time, String nonce) {
        // Ordered by parameter name, with apiSig excluded from the signed text.
        String query = "apiKey=" + key + "&contestId=" + contestId + "&showUnofficial=true&time=" + time;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-512").digest(
                    (nonce + "/" + METHOD + "?" + query + "#" + secret).getBytes(StandardCharsets.UTF_8));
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
                if (eligibleHandles.contains(handle.strip().toLowerCase(Locale.ROOT))) handles.add(handle);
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
                contestType, frozen.isBoolean() ? frozen.booleanValue() : null);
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
