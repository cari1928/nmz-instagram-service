package com.instagram.fanout.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * The {@code PostPublished} event on Kafka.
 *
 * @param postId id of the published post
 * @param authorId id of its author
 * @param createdAt creation time; its epoch milliseconds are the feed score
 */
public record PostPublishedEvent(UUID postId, UUID authorId, Instant createdAt) {
}
