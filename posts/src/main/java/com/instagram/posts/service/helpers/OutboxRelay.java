package com.instagram.posts.service.helpers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import com.instagram.posts.dao.repository.OutboxRelayRepository;
import com.instagram.posts.dto.PendingEvent;

/**
 * Publishes unpublished outbox rows to Kafka. Delivery is at-least-once; a failure stops the batch and the rest is
 * retried on the next run. Switched off with {@code app.outbox.relay.enabled=false}.
 */
@Component
@EnableConfigurationProperties(OutboxProperties.class)
@ConditionalOnProperty(name = "app.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRelayRepository repository;
    private final OutboxPublisher publisher;
    private final TransactionTemplate tx;
    private final OutboxProperties properties;

    public OutboxRelay(OutboxRelayRepository repository, OutboxPublisher publisher, TransactionTemplate tx,
            OutboxProperties properties) {
        this.repository = repository;
        this.publisher = publisher;
        this.tx = tx;
        this.properties = properties;
    }

    /** Runs one batch in one transaction. Never throws, so the scheduler keeps running. */
    @Scheduled(fixedDelayString = "${app.outbox.poll-interval:PT0.5S}")
    public void run() {
        try {
            tx.executeWithoutResult(status -> publishBatch());
        } catch (RuntimeException e) {
            LOG.warn("Outbox relay run failed", e);
        }
    }

    private void publishBatch() {
        List<PendingEvent> batch = repository.lockBatch(properties.batchSize());
        List<UUID> acknowledged = new ArrayList<>();
        for (PendingEvent event : batch) {
            if (!OutboxEventFactory.POST_PUBLISHED.equals(event.type())) {
                LOG.error("Unknown outbox event type {} for event {}, stopping the batch", event.type(), event.id());
                break;
            }
            try {
                publisher.publish(event);
                acknowledged.add(event.id());
            } catch (RuntimeException e) {
                LOG.warn("Could not publish outbox event {}, retrying on the next run", event.id(), e);
                break;
            }
        }
        // Marked even after a failure above: the acknowledged ones are already in Kafka
        repository.markPublished(acknowledged);
    }
}
