package com.instagram.posts.service.helpers;

import com.instagram.posts.dto.PendingEvent;

/** Sends one outbox event to the broker; an interface so the relay can be tested without Kafka. */
public interface OutboxPublisher {

    /**
     * Sends the event and waits for the broker acknowledgement.
     *
     * @param event the event to publish
     * @throws RuntimeException if the send fails or is not acknowledged in time
     */
    void publish(PendingEvent event);
}
