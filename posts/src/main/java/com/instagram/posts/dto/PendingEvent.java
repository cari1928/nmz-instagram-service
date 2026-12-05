package com.instagram.posts.dto;

import java.util.UUID;

/**
 * An unpublished outbox row as read by the relay.
 *
 * @param id outbox row id, sent as the {@code eventId} header
 * @param type event type, e.g. {@code PostPublished}
 * @param payload the JSON payload, sent as the message value
 */
public record PendingEvent(UUID id, String type, String payload) {
}
