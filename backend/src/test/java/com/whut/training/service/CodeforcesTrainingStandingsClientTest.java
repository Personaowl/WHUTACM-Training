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
                .isEqualTo("apiKey=test-key&contestId=123456&time=1800000000&apiSig=a0b1c2"
                        + "c3c9b717dc2b7f66aa708071371b46b7facf907f9422291041bb9f608aa23413d3"
                        + "aa499c455312bd28c3f66a6fb131c8704976a27025641ce064494852cb4862");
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
