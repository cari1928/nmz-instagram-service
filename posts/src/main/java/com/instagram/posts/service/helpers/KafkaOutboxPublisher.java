package com.instagram.posts.service.helpers;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import com.instagram.posts.dto.PendingEvent;

import tools.jackson.databind.json.JsonMapper;

/**
 * Publishes to the {@code post-published} topic: key is the payload's {@code authorId}, value is the payload as is,
 * header {@code eventId} is the outbox row id.
 */
@Component
public class KafkaOutboxPublisher implements OutboxPublisher {

    public static final String TOPIC = "post-published";
    static final Duration ACK_TIMEOUT = Duration.ofSeconds(5);

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final KafkaTemplate<String, String> kafka;

    public KafkaOutboxPublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void publish(PendingEvent event) {
        String authorId = JSON.readTree(event.payload()).get("authorId").asString();
        ProducerRecord<String, String> record = new ProducerRecord<>(TOPIC, authorId, event.payload());
        record.headers().add("eventId", event.id().toString().getBytes(StandardCharsets.UTF_8));
        try {
            kafka.send(record).get(ACK_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing " + event.id(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Kafka did not acknowledge " + event.id(), e);
        }
    }
}
