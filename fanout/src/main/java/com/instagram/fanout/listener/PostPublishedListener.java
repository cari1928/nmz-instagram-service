package com.instagram.fanout.listener;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.instagram.fanout.dto.PostPublishedEvent;
import com.instagram.fanout.service.FanoutService;
import com.instagram.fanout.service.helpers.InvalidEventException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Consumes {@code post-published}, parses the JSON payload itself and delegates to the fan-out. */
@Component
public class PostPublishedListener {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final FanoutService fanout;

    public PostPublishedListener(FanoutService fanout) {
        this.fanout = fanout;
    }

    /**
     * Handles one message: a bad payload fails with a non-retryable error, anything else is retried by the error
     * handler.
     *
     * @param payload the JSON value of the Kafka record
     */
    @KafkaListener(topics = "post-published", groupId = "${app.fanout.group-id}",
            concurrency = "${app.fanout.concurrency}")
    public void onMessage(String payload) {
        fanout.fanOut(parse(payload));
    }

    /**
     * Parses and validates a payload.
     *
     * @param payload the JSON text {@code {"postId", "authorId", "createdAt"}}
     * @return the event
     * @throws InvalidEventException if the JSON is broken or a field is missing or malformed
     */
    static PostPublishedEvent parse(String payload) {
        try {
            JsonNode node = JSON.readTree(payload);
            return new PostPublishedEvent(UUID.fromString(field(node, "postId")),
                    UUID.fromString(field(node, "authorId")), Instant.parse(field(node, "createdAt")));
        } catch (InvalidEventException e) {
            throw e;
        } catch (IllegalArgumentException | DateTimeParseException | tools.jackson.core.JacksonException e) {
            throw new InvalidEventException("Invalid PostPublished payload: " + e.getMessage(), e);
        }
    }

    private static String field(JsonNode node, String name) {
        JsonNode value = node == null ? null : node.get(name);
        if (value == null || value.isNull() || value.asString().isBlank()) {
            throw new InvalidEventException("PostPublished payload has no " + name);
        }
        return value.asString();
    }
}
