package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import com.whut.training.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;

class SystemHistoryTest {
    @Test void validatesWindowsAndPreservesGapsAndObservedFailures() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var requests = new AtomicInteger();
        server.createContext("/api/v1/query_range", exchange -> {
            var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            var params = Pattern.compile("&start=(\\d+)&end=(\\d+)&step=(\\d+)").matcher(body);
            if (!params.find()) throw new java.io.IOException();
            long start = Long.parseLong(params.group(1)), end = Long.parseLong(params.group(2));
            String json = requests.incrementAndGet() == 1 ? "invalid response" : """
                    {"status":"success","data":{"resultType":"matrix","result":[
                      {"metric":{"series":"cpu","secret":"ignored"},"values":[[%d,"4.5"],[%d,"NaN"]]},
                      {"metric":{"series":"passed"},"values":[[%d,"0"]]},
                      {"metric":{"series":"probes"},"values":[[%d,"2"]]},
                      {"metric":{"series":"unknown"},"values":[[%d,"99"]]}
                    ]}}
                    """.formatted(start, end, end, end, start);
            var bytes = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) { out.write(bytes); }
        });
        server.start();
        try {
            var history = new SystemHistory(new ObjectMapper(), server.getAddress().getPort());
            assertThatThrownBy(() -> history.read("24h")).isInstanceOfSatisfying(BusinessException.class,
                    e -> assertThat(e.getCode()).isEqualTo(503));
            var day = history.read("24h");
            assertThat(history.read("24h")).isSameAs(day);
            assertThat(day.step()).isEqualTo(300);
            assertThat(day.values()).hasSize(6).doesNotContainKey("unknown");
            assertThat(day.values().get("cpu")).hasSize(288);
            assertThat(day.values().get("cpu")[0]).isEqualTo(4.5);
            assertThat(day.values().get("cpu")[287]).isNull();
            assertThat(day.values().get("passed")[286]).isNull();
            assertThat(day.values().get("passed")[287]).isZero();
            assertThat(day.values().get("probes")[287]).isEqualTo(2);
            assertThat(history.read("1h").values().get("load")).hasSize(30);
            assertThat(history.read("7d").values().get("latency")).hasSize(336);
            assertThat(requests.get()).isEqualTo(4);
        } finally {
            server.stop(0);
        }
    }
}
