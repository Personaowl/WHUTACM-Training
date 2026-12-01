package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CodeforcesTrainingStandingsClientTest {
    private final ObjectMapper json = new ObjectMapper();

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
}
