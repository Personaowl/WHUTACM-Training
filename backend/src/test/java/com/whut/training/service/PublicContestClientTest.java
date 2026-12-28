package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;

class PublicContestClientTest {
    private final PublicContestClient client = new PublicContestClient(new ObjectMapper(), null);

    private ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }

    @Test void nowcoderUsesIndexInsteadOfInternalProblemIdAndRejectsPartialPages() throws Exception {
        String json = """
                {"code":0,"data":{"basicInfo":{"contestId":146164,"problemCount":1},
                "data":[{"title":"qc的书","index":"A","problemId":330864,"myStatus":"未通过"}]}}
                """;
        var p = client.nowcoder("146164", json).get(0);
        assertThat(p.title()).isEqualTo("qc的书");
        assertThat(p.link()).isEqualTo("https://ac.nowcoder.com/acm/contest/146164/A");
        assertThat(UpsolveProblemLink.normalize(p.link() + "?from=share")).isEqualTo(p.link());
        assertThatThrownBy(() -> client.nowcoder("146165", json)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> client.nowcoder("146164", json.replace(":1}", ":2}"))).isInstanceOf(IOException.class);
    }

    @Test void atcoderUsesActualTaskHrefAndPublicResultsOnly() throws Exception {
        var doc = Jsoup.parse("""
                <table><tr><td><a href="/contests/abc1/tasks/abc1_1">A</a></td>
                <td><a href="/contests/abc1/tasks/abc1_1">Test</a></td></tr></table>
                """);
        assertThat(client.tasks("abc1", doc).get(0).link()).endsWith("/abc1_1");
        assertThatThrownBy(() -> client.tasks("abc2", doc)).isInstanceOf(IOException.class);
        var scores = client.results("abc1", stream("""
                [{"ContestScreenName":"abc1.contest.atcoder.jp","Place":2,"UserScreenName":"Other"},
                 {"ContestScreenName":"abc1.contest.atcoder.jp","Place":5,"UserScreenName":"Me",
                  "Performance":1370,"IsRated":false,"NewRating":0}]
                """), Set.of("me"));
        assertThat(scores).hasSize(1);
        assertThat(scores.get(0).rank()).isEqualTo(5);
        assertThat(scores.get(0).newRating()).isNull();
        assertThatThrownBy(() -> client.results("abc1", stream("[]"), Set.of())).isInstanceOf(IOException.class);
    }

    @Test void streamsOnlyMatchingOfficialScoresAndKeepsSourceRank() throws Exception {
        String json = """
                {"status":"OK","result":{"contest":{"id":2000,"phase":"FINISHED","type":"CF","frozen":false},
                "problems":[{"index":"D1","name":"Test","rating":1600,"points":1000}],"rows":[
                {"party":{"members":[{"handle":"other"}]}},
                {"party":{"participantType":"CONTESTANT","members":[{"handle":"Me"}]},
                "rank":345,"points":750,"penalty":0,"problemResults":[
                {"points":750,"type":"FINAL","rejectedAttemptCount":2,"bestSubmissionTimeSeconds":356}]}]}}
                """;
        var data = client.codeforces("2000",stream(json),Set.of("me"));
        assertThat(data.problems().get(0).link()).endsWith("/2000/problem/D1");
        assertThat(data.problems().get(0).maxPoints()).isEqualTo(1000d);
        assertThat(data.results()).hasSize(1);
        var score = data.results().get(0);
        assertThat(score.rank()).isEqualTo(345);
        assertThat(score.scores()).containsExactly(750d);
        assertThat(score.penalty()).isNull();
        assertThat(score.problemResults().get(0).bestSubmissionTimeSeconds()).isEqualTo(356);
        assertThat(score.problemResults().get(0).rejectedAttempts()).isEqualTo(2);
        var icpc = client.codeforces("2000",stream(json.replace("\"CF\"", "\"ICPC\"")
                .replace("\"penalty\":0", "\"penalty\":45")),Set.of("me"));
        assertThat(icpc.results().get(0).penalty()).isEqualTo(45);
        assertThatThrownBy(() -> client.codeforces("2000",stream(json.substring(0,220)),Set.of("me")))
                .isInstanceOf(IOException.class);
    }

    @Test
    @EnabledIfSystemProperty(named = "archive.live", matches = "true")
    void smokeScheduleDiscovery() {
        var sources = new AtCoderContestService("https://atcoder.jp/contests/?lang=en", 15,
                "https://codeforces.com/api/contest.list?gym=false", "https://ac.nowcoder.com/acm/contest/vip-index",
                "https://www.luogu.com.cn/contest/list");
        var now = java.time.Instant.now().getEpochSecond();
        var items = java.util.stream.Stream.of(sources.fetchAtCoder(), sources.fetchNowcoder(), sources.fetchCodeforces())
                .flatMap(java.util.List::stream).filter(c -> c.endSeconds() <= now && c.endSeconds() > now - 14 * 86400L)
                .collect(java.util.stream.Collectors.groupingBy(c -> c.platform(), java.util.stream.Collectors.counting()));
        System.out.println("Discovered recent contests: " + items);
        assertThat(items).containsKeys("CODEFORCES", "ATCODER", "NOWCODER");
    }

    @Test
    @EnabledIfSystemProperty(named = "archive.live", matches = "true")
    void smokePublicContests() throws Exception {
        var queue = new CodeforcesRequestCoordinator(2100);
        queue.start();
        try {
            var live = new PublicContestClient(new ObjectMapper(), queue);
            assertThat(live.fetch("NOWCODER", "146164", Set.of()).problems()).hasSize(6);
            var at = live.fetch("ATCODER", "abc400", Set.of());
            assertThat(at.problems()).isNotEmpty();
            assertThat(at.results()).isEmpty();
            var cf = live.fetch("CODEFORCES", "2000", Set.of());
            assertThat(cf.problems()).hasSize(8);
            assertThat(cf.results()).isEmpty();
        } finally {
            queue.shutdown();
        }
    }
}
