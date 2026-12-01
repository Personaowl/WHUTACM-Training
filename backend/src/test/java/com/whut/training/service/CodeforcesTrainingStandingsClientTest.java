package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.whut.training.domain.dto.TeamTrainingResources.IcpcStatus;
import com.whut.training.domain.dto.TeamTrainingResources.PracticeStatus;
import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.Callable;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class CodeforcesTrainingStandingsClientTest {
    private final ObjectMapper json = new ObjectMapper();
    private static final String ICPC_RESPONSE = """
            {"status":"OK","result":{"contest":{"id":123456,"phase":"FINISHED","type":"ICPC","frozen":false,
              "startTimeSeconds":1000,"durationSeconds":3600},
              "problems":[{"index":"A","name":"First"},{"index":"B","name":"Second"},{"index":"C","name":"Third"}],
              "rows":[{"party":{"participantType":"VIRTUAL","members":[{"handle":"Owl"}]},
                "rank":5,"points":1,"penalty":79,"problemResults":[
                  {"points":1,"type":"FINAL","rejectedAttemptCount":1,"bestSubmissionTimeSeconds":3545},
                  {"points":0,"type":"FINAL","rejectedAttemptCount":2},
                  {"points":0,"type":"FINAL","rejectedAttemptCount":0}]}]}}
            """;

    @Test void signingUsesSortedParametersAndDoesNotSendSecret() {
        assertThat(CodeforcesTrainingStandingsClient.signedQuery("test-key", "test-secret", "123456", 1800000000L, "a0b1c2"))
                .isEqualTo("apiKey=test-key&contestId=123456&showUnofficial=true&time=1800000000&apiSig=a0b1c2"
                        + "1e48cb6e835eb340476b64a700dfb73adc43b489d63d9f8e6a28655a7ded49308fab"
                        + "a05d1a17ba6a2bf70bb6b07d719fa791e7119a9c52e7bf24d3981fbd60f5");
    }

    @Test void rejectsInProgressContestAndDoesNotExposeRemoteErrors() throws Exception {
        var pending = json.readTree("""
                {"status":"OK","result":{"contest":{"id":123456,"phase":"CODING"},"problems":[],"rows":[]}}
                """);
        assertThatThrownBy(() -> CodeforcesTrainingStandingsClient.parse(pending, "123456", Set.of(), 1L))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(409));
        var upstreamError = json.readTree("""
                {"status":"FAILED","comment":"sensitive upstream response"}
                """);
        assertThatThrownBy(() -> CodeforcesTrainingStandingsClient.parse(upstreamError, "123456", Set.of(), 1L))
                .isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(502);
                    assertThat(e.getMessage()).doesNotContain("sensitive upstream response");
                });
    }

    @Test void icpcBoardUsesTheOriginalPenaltyAndFullProblemResults() throws Exception {
        var board = parseIcpc(ICPC_RESPONSE);
        assertThat(board.icpcStatus()).isEqualTo(IcpcStatus.AVAILABLE);
        var row = board.rows().get(0);
        assertThat(row.rank()).isEqualTo(5);
        assertThat(row.penalty()).isEqualTo(79);
        assertThat(row.problemResults().get(0).bestSubmissionTimeSeconds()).isEqualTo(3545);
        assertThat(row.problemResults().get(1).rejectedAttempts()).isEqualTo(2);
    }

    @Test void hidesBoardWhenItsFormatOrFinalScoringCannotBeVerified() throws Exception {
        assertThat(parseIcpc(ICPC_RESPONSE.replace("\"ICPC\"", "\"IOI\"")).icpcStatus()).isEqualTo(IcpcStatus.NOT_ICPC);
        for (var incomplete : new String[] {
                ICPC_RESPONSE.replace("\"penalty\":79,", ""),
                ICPC_RESPONSE.replace("\"frozen\":false", "\"frozen\":true"),
                ICPC_RESPONSE.replace("\"type\":\"FINAL\"", "\"type\":\"PRELIMINARY\""),
                ICPC_RESPONSE.replace(",\"bestSubmissionTimeSeconds\":3545", ""),
                ICPC_RESPONSE.replace(",\"rejectedAttemptCount\":2", ""),
                ICPC_RESPONSE.replace("\"rank\":5,\"points\":1", "\"rank\":5,\"points\":2")
        }) assertThat(parseIcpc(incomplete).icpcStatus()).isEqualTo(IcpcStatus.INCOMPLETE);
    }

    @Test void practiceScanKeepsOnlyBoundContestMembersWithAcceptedPracticeAfterEnd() throws Exception {
        var submissions = json.createArrayNode();
        String base = """
                {"contestId":123456,"creationTimeSeconds":4600,"verdict":"OK","problem":{"index":"B"},
                 "author":{"participantType":"PRACTICE","members":[{"handle":"OwL"}]}}
                """;
        submissions.add(json.readTree(base));
        submissions.add(json.readTree(base)); // Duplicate AC only marks the problem once.
        submissions.add(json.readTree(base.replace("\"B\"", "\"A\"").replace("4600", "4599")));
        submissions.add(json.readTree(base.replace("\"B\"", "\"A\"").replace("PRACTICE", "VIRTUAL")));
        submissions.add(json.readTree(base.replace("\"B\"", "\"A\"").replace("123456", "777777")));
        submissions.add(json.readTree(base.replace("\"B\"", "\"A\"").replace("OwL", "Other")));
        submissions.add(json.readTree(base.replace("\"B\"", "\"A\"").replace("\"OK\"", "\"WRONG_ANSWER\"")));
        submissions.add(json.readTree(base.replace("\"B\"", "\"Z\"")));
        var solved = new java.util.HashMap<String, Set<String>>();
        CodeforcesTrainingStandingsClient.collectPractice(submissions, "123456", 4600L, Set.of("owl"), Set.of("A", "B"), solved);
        assertThat(solved).containsOnlyKeys("owl").containsEntry("owl", Set.of("B"));
    }

    @Test void partialPracticePageFailureStillReturnsConfirmedMarkers() throws Exception {
        var coordinator = mock(CodeforcesRequestCoordinator.class);
        var client = new CodeforcesTrainingStandingsClient(coordinator, json, "test-key", "test-secret");
        var root = json.createObjectNode().put("status", "OK");
        var submissions = root.putArray("result");
        var submission = json.readTree("""
                {"contestId":123456,"creationTimeSeconds":5000,"verdict":"OK","problem":{"index":"B"},
                 "author":{"participantType":"PRACTICE","members":[{"handle":"owl"}]}}
                """);
        for (int i = 0; i < 500; i++) submissions.add(submission);
        when(coordinator.execute(eq(CodeforcesRequestCoordinator.Priority.BACKGROUND), anyLong(),
                org.mockito.ArgumentMatchers.<Callable<JsonNode>>any())).thenReturn(root).thenThrow(new IOException("unavailable"));
        var board = parseIcpc(ICPC_RESPONSE);
        assertThat(board.endTimeSeconds()).isEqualTo(4600L);
        var practice = client.fetchPractice("123456", board);
        assertThat(practice.status()).isEqualTo(PracticeStatus.PARTIAL);
        assertThat(practice.solvedByHandle()).containsEntry("owl", java.util.List.of("B"));
    }

    private com.whut.training.domain.dto.TeamTrainingResources.Standings parseIcpc(String response) throws Exception {
        return CodeforcesTrainingStandingsClient.parse(json.readTree(response), "123456", Set.of("owl"), 1L);
    }
}
