package com.whut.training.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.ConnectionFactory;
import com.whut.training.domain.dto.WeeklyBriefing;
import com.whut.training.exception.BusinessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class WeeklyBriefingPublisher {
    static final String QUEUE = "whut.weekly.v1";
    private final ConnectionFactory broker;
    private final ObjectMapper mapper;
    private final AtomicBoolean publishing = new AtomicBoolean();

    public WeeklyBriefingPublisher(ObjectMapper mapper,
            @Value("${WHUT_RABBIT_ENABLED:false}") boolean enabled,
            @Value("${WHUT_RABBIT_PASSWORD:}") String password) {
        this.mapper = mapper;
        this.broker = enabled && !password.isBlank() ? connectionFactory(password) : null;
    }

    static ConnectionFactory connectionFactory(String password) {
        var factory = new ConnectionFactory();
        factory.setHost("127.0.0.1");
        factory.setVirtualHost("whut");
        factory.setUsername("whut_weekly");
        factory.setPassword(password);
        factory.setConnectionTimeout(2000);
        factory.setHandshakeTimeout(3000);
        factory.setChannelRpcTimeout(3000);
        factory.setShutdownTimeout(2000);
        factory.setAutomaticRecoveryEnabled(false);
        return factory;
    }

    public boolean enabled() { return broker != null; }

    public record Receipt(String messageId, String reportKey, String status) {}

    // Manual, low-frequency sends only. No broker connection on application startup or on check-in.
    public Receipt publish(WeeklyBriefing report) {
        if (!enabled()) throw new BusinessException(503, "周报消息队列未启用");
        if (report.members() == 0) throw new BusinessException(400, "没有现役队员，不发送空周报");
        if (!publishing.compareAndSet(false, true)) throw new BusinessException(409, "正在发布周报");
        try (var connection = broker.newConnection("whut-weekly");
             var channel = connection.createChannel()) {
            return send(channel, QUEUE, report);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (IOException | TimeoutException | RuntimeException ex) {
            throw unavailable();
        } finally {
            publishing.set(false);
        }
    }

    private BusinessException unavailable() {
        return new BusinessException(503, "未能确认周报入队，请检查消息服务后再操作");
    }

    Receipt send(Channel channel, String queue, WeeklyBriefing report)
            throws IOException, InterruptedException, TimeoutException {
        channel.queueDeclare(queue, true, false, false, Map.of(
                "x-message-ttl", 14 * 24 * 60 * 60 * 1000,
                "x-max-length", 64, "x-overflow", "reject-publish"));
        channel.confirmSelect();
        var returned = new AtomicBoolean();
        channel.addReturnListener(message -> returned.set(true));
        String id = UUID.randomUUID().toString();
        var properties = new AMQP.BasicProperties.Builder().messageId(id).type(report.type())
                .contentType("application/json").contentEncoding("UTF-8").deliveryMode(2).build();
        channel.basicPublish("", queue, true, properties, mapper.writeValueAsBytes(report));
        channel.waitForConfirmsOrDie(4000);
        if (returned.get()) throw new IOException("No route to weekly queue");
        return new Receipt(id, report.reportKey(), "QUEUED");
    }
}
