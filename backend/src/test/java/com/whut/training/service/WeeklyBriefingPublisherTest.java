package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ReturnCallback;
import com.whut.training.domain.dto.WeeklyBriefing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class WeeklyBriefingPublisherTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final WeeklyBriefingPublisher publisher = new WeeklyBriefingPublisher(mapper, false, "");
    private final WeeklyBriefing report = new WeeklyBriefing("weekly-training.v1", "synthetic-probe",
            "2020-01-06", "2020-01-12", 1, 0, 0, 1, List.of());

    @Test void returnedOrUnconfirmedMessagesAreNotSuccesses() throws Exception {
        var channel = mock(Channel.class);
        doAnswer(call -> {
            call.<ReturnCallback>getArgument(0).handle(null);
            return null;
        }).when(channel).addReturnListener(any(ReturnCallback.class));
        assertThatThrownBy(() -> publisher.send(channel, "probe", report)).isInstanceOf(IOException.class);
        verify(channel).basicPublish(eq(""), eq("probe"), eq(true), any(AMQP.BasicProperties.class), any(byte[].class));
        var failed = mock(Channel.class);
        doThrow(new IOException("nack")).when(failed).waitForConfirmsOrDie(anyLong());
        assertThatThrownBy(() -> publisher.send(failed, "probe", report)).hasMessage("nack");
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "WHUT_RABBIT_SMOKE", matches = "true")
    void roundTripOnlyInIsolatedVirtualHost() throws Exception {
        var factory = WeeklyBriefingPublisher.connectionFactory(System.getenv("WHUT_RABBIT_PASSWORD"));
        factory.setVirtualHost("whut-probe");
        try (var connection = factory.newConnection(); var channel = connection.createChannel()) {
            String queue = WeeklyBriefingPublisher.QUEUE;
            var receipt = publisher.send(channel, queue, report);
            var message = channel.basicGet(queue, true);
            assertThat(message.getProps().getMessageId()).isEqualTo(receipt.messageId());
            assertThat(message.getProps().getDeliveryMode()).isEqualTo(2);
            assertThat(mapper.readValue(message.getBody(), WeeklyBriefing.class)).isEqualTo(report);
            assertThat(receipt.status()).isEqualTo("QUEUED");
        }
    }
}
