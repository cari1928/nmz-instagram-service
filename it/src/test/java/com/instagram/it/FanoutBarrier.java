package com.instagram.it;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.OffsetSpec;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * Waits until no outbox row is unpublished and the fan-out consumer group has no lag. The offset is committed only
 * after an event is fully processed, so zero lag means the fan-out has finished.
 */
@Component
public class FanoutBarrier {

    private static final Logger LOG = LoggerFactory.getLogger(FanoutBarrier.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final JdbcTemplate jdbc;
    private final String group;
    private final AdminClient admin = AdminClient.create(
            Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, SharedContainers.KAFKA.getBootstrapServers()));

    public FanoutBarrier(JdbcTemplate jdbc, @Value("${app.fanout.group-id}") String group) {
        this.jdbc = jdbc;
        this.group = group;
    }

    /**
     * Blocks until the outbox is drained and the consumer lag is 0. On timeout it logs a warning and returns, so a
     * stuck test cleanup does not hide the test's own result.
     */
    public void awaitIdle() {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        try {
            while (System.nanoTime() < deadline) {
                if (unpublished() == 0 && lag() == 0) {
                    return;
                }
                Thread.sleep(50);
            }
            LOG.warn("Fan-out did not go idle within {}: unpublished={}, lag={}", TIMEOUT, unpublished(), lag());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Total number of messages the consumer group has not committed yet.
     *
     * @return the lag over all partitions of the topic
     */
    public long lag() {
        try {
            List<TopicPartition> partitions = admin.describeTopics(List.of(SharedContainers.TOPIC)).allTopicNames()
                    .get().get(SharedContainers.TOPIC).partitions().stream()
                    .map(p -> new TopicPartition(SharedContainers.TOPIC, p.partition())).toList();
            Map<TopicPartition, OffsetAndMetadata> committed = admin.listConsumerGroupOffsets(group)
                    .partitionsToOffsetAndMetadata().get();
            var ends = admin.listOffsets(partitions.stream()
                    .collect(Collectors.toMap(p -> p, p -> OffsetSpec.latest()))).all().get();
            long lag = 0;
            for (TopicPartition p : partitions) {
                OffsetAndMetadata done = committed.get(p);
                lag += ends.get(p).offset() - (done == null ? 0 : done.offset());
            }
            return lag;
        } catch (Exception e) {
            throw new IllegalStateException("Could not read the consumer lag", e);
        }
    }

    private int unpublished() {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE published = false", Integer.class);
    }

    @PreDestroy
    void close() {
        admin.close();
    }
}
