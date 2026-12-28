package com.whut.training.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.domain.dto.ContestArchive.*;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.*;

@Component
public class PublicContestClient {
    private static final Logger log = LoggerFactory.getLogger(PublicContestClient.class);
    private static final String AT = "https://atcoder.jp/contests/";
    private static final String NC = "https://ac.nowcoder.com/acm/contest/";
    private final ObjectMapper mapper;
    private final CodeforcesRequestCoordinator coordinator;

    public PublicContestClient(ObjectMapper mapper, CodeforcesRequestCoordinator coordinator) {
        this.mapper = mapper;
        this.coordinator = coordinator;
    }

    private Connection request(String url) {
        return Jsoup.connect(url).userAgent("WHUT-ACM Training Platform/1.0")
                .followRedirects(false).ignoreContentType(true).timeout(18000);
    }

    Snapshot fetch(String platform, String id, Set<String> handles) throws IOException, InterruptedException {
        if (!id.matches("[A-Za-z0-9_-]{1,100}")) throw new IOException("Invalid contest ID");
        return switch (platform) {
            case "NOWCODER" -> new Snapshot(nowcoder(id, request(NC + "problem-list?id=" + id + "&pageSize=100").execute().body()), null);
            case "ATCODER" -> atcoder(id, handles);
            case "CODEFORCES" -> {
                // Public regular contests accept only contestId. Release the shared API queue
                // after starting the response, then consume the large stream on our own worker.
                var response = coordinator.execute(CodeforcesRequestCoordinator.Priority.BACKGROUND, () ->
                        request("https://codeforces.com/api/contest.standings?contestId=" + id)
                                .maxBodySize(96 * 1024 * 1024).execute());
                try (var stream = response.bodyStream()) {
                    yield codeforces(id, stream, handles);
                }
            }
            default -> throw new IOException("Unsupported platform");
        };
    }

    List<Problem> nowcoder(String id, String body) throws IOException {
        var root = mapper.readTree(body);
        var tasks = root.path("data").path("data");
        var info = root.path("data").path("basicInfo");
        if (!id.equals(info.path("contestId").asText()) || info.path("problemCount").asInt() != tasks.size())
            throw new IOException("Incomplete Nowcoder tasks");
        if (root.path("code").asInt(-1) != 0 || !tasks.isArray() || tasks.isEmpty()) throw new IOException("No tasks");
        var problems = new ArrayList<Problem>();
        for (var task : tasks) {
            String index = task.path("index").asText("");
            String title = task.path("title").asText("").strip();
            if (!index.matches("[A-Za-z0-9]+") || title.isEmpty()) throw new IOException("Invalid task");
            problems.add(new Problem(index, title, NC + id + "/" + index, null, null));
        }
        return problems;
    }

    private Snapshot atcoder(String id, Set<String> handles) {
        List<Problem> problems = null;
        List<Score> results = null;
        try {
            problems = tasks(id, request(AT + id + "/tasks?lang=en").get());
        } catch (IOException e) {
            log.warn("AtCoder tasks unavailable id={}", id);
        }
        try (var stream = request(AT + id + "/results/json").maxBodySize(32 * 1024 * 1024).execute().bodyStream()) {
            results = results(id, stream, handles);
        } catch (IOException e) {
            log.warn("AtCoder results unavailable id={}", id);
        }
        return new Snapshot(problems, results);
    }

    List<Problem> tasks(String id, Document doc) throws IOException {
        var problems = new ArrayList<Problem>();
        for (var row : doc.select("table tbody tr")) {
            var index = row.selectFirst("td:first-child a[href]");
            var title = row.selectFirst("td:nth-child(2) a[href]");
            if (index == null || title == null) continue;
            String href = title.attr("href").split("[?]")[0];
            if (!href.matches("/contests/" + id + "/tasks/[A-Za-z0-9_-]+")) continue;
            problems.add(new Problem(index.text(), title.text(), "https://atcoder.jp" + href, null, null));
        }
        if (problems.isEmpty()) throw new IOException("No tasks");
        return problems;
    }

    List<Score> results(String id, InputStream stream, Set<String> handles) throws IOException {
        var scores = new ArrayList<Score>();
        try (JsonParser p = mapper.createParser(stream)) {
            if (p.nextToken() != JsonToken.START_ARRAY) throw new IOException("No results");
            boolean valid = false;
            while (p.nextToken() == JsonToken.START_OBJECT) {
                JsonNode row = mapper.readTree(p);
                String contest = row.path("ContestScreenName").asText().replaceFirst("\\.contest\\.atcoder\\.jp$", "");
                if (!id.equalsIgnoreCase(contest)) throw new IOException("Unexpected contest");
                String handle = row.path("UserScreenName").asText("");
                int rank = row.path("Place").asInt();
                if (rank < 1 || handle.isBlank()) continue;
                valid = true;
                if (!handles.contains(handle.toLowerCase(Locale.ROOT))) continue;
                boolean rated = row.path("IsRated").asBoolean();
                scores.add(new Score(handle, rank, null, null, List.of(), number(row.get("Performance")),
                        rated ? number(row.get("OldRating")) : null, rated ? number(row.get("NewRating")) : null, null));
            }
            if (!valid || p.currentToken() != JsonToken.END_ARRAY) throw new IOException("Incomplete results");
        }
        return scores;
    }

    private Integer number(JsonNode node) {
        return node != null && node.isIntegralNumber() ? node.intValue() : null;
    }

    Snapshot codeforces(String id, InputStream stream, Set<String> handles) throws IOException {
        var root = mapper.createObjectNode();
        var result = root.putObject("result");
        try (JsonParser p = mapper.createParser(stream)) {
            if (p.nextToken() != JsonToken.START_OBJECT) throw new IOException("No standings");
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String field = p.currentName();
                var token = p.nextToken();
                if ("status".equals(field)) root.put("status", p.getValueAsString());
                else if ("result".equals(field) && token == JsonToken.START_OBJECT) {
                    while (p.nextToken() == JsonToken.FIELD_NAME) {
                        String key = p.currentName();
                        p.nextToken();
                        if ("rows".equals(key) && p.currentToken() == JsonToken.START_ARRAY) {
                            var kept = result.putArray("rows");
                            while (p.nextToken() == JsonToken.START_OBJECT) {
                                JsonNode row = mapper.readTree(p);
                                for (var member : row.path("party").path("members")) {
                                    if (handles.contains(member.path("handle").asText().toLowerCase(Locale.ROOT))) {
                                        kept.add(row);
                                        break;
                                    }
                                }
                            }
                            if (p.currentToken() != JsonToken.END_ARRAY) throw new IOException("Incomplete rows");
                        } else if ("problems".equals(key) || "contest".equals(key)) {
                            result.set(key, mapper.readTree(p));
                        } else p.skipChildren();
                    }
                    if (p.currentToken() != JsonToken.END_OBJECT) throw new IOException("Incomplete result");
                } else p.skipChildren();
            }
            if (p.currentToken() != JsonToken.END_OBJECT) throw new IOException("Incomplete response");
        }
        var board = CodeforcesTrainingStandingsClient.parse(root, id, handles, Instant.now().getEpochSecond());
        var problems = new ArrayList<Problem>();
        for (var task : board.problems()) {
            if (!task.index().matches("[A-Za-z0-9]+")) throw new IOException("Unexpected index");
            var problem = result.path("problems").get(problems.size());
            var points = problem.path("points");
            problems.add(new Problem(task.index(), task.name(),
                    "https://codeforces.com/contest/" + id + "/problem/" + task.index(), number(problem.get("rating")),
                    points.isNumber() && points.asDouble() > 0 ? points.asDouble() : null));
        }
        if (Boolean.TRUE.equals(board.frozen())) return new Snapshot(problems, null);
        var scores = new ArrayList<Score>();
        for (var row : board.rows()) {
            if (row.rank() == null) continue;
            for (String handle : row.handles()) {
                scores.add(new Score(handle, row.rank(), row.points(),
                        "ICPC".equals(board.contestType()) ? row.penalty() : null, row.problemPoints(),
                        null, null, null, row.problemResults()));
            }
        }
        return new Snapshot(problems, scores);
    }
}
