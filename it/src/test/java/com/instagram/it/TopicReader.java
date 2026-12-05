package com.instagram.it;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;

/**
 * A plain consumer on the shared broker: fresh group id, every partition read from the beginning. The topic keeps
 * old messages across tests, so callers always filter by the ids of their own test.
 */
public class TopicReader implements AutoCloseable {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);
    private static final Duration SETTLE = Duration.ofSeconds(1);

    private final KafkaConsumer<String, String> consumer;

    public TopicReader() {
        consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, SharedContainers.KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "it-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, "false"),
                new StringDeserializer(), new StringDeserializer());
        List<TopicPartition> partitions = consumer.partitionsFor(SharedContainers.TOPIC).stream()
                .map(p -> new TopicPartition(p.topic(), p.partition())).toList();
        consumer.assign(partitions);
        consumer.seekToBeginning(partitions);
    }

    /**
     * Reads until {@code expected} matching records arrived (or the timeout passes), then keeps reading for one more
     * second so duplicates show up.
     *
     * @param mine selects the records of the calling test
     * @param expected how many matching records should arrive
     * @return the matching records in arrival order (offset order within a partition)
     */
    public List<ConsumerRecord<String, String>> await(Predicate<ConsumerRecord<String, String>> mine, int expected) {
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (found.size() < expected && System.nanoTime() < deadline) {
            consumer.poll(Duration.ofMillis(200)).forEach(r -> {
                if (mine.test(r)) {
                    found.add(r);
                }
            });
        }
        long settleUntil = System.nanoTime() + SETTLE.toNanos();
        while (System.nanoTime() < settleUntil) {
            consumer.poll(Duration.ofMillis(200)).forEach(r -> {
                if (mine.test(r)) {
                    found.add(r);
                }
            });
        }
        return found;
    }

    /**
     * Reads the {@code eventId} header of a record.
     *
     * @param record a record of the topic
     * @return the outbox row id as text, or null for messages that did not come from the relay
     */
    public static String eventId(ConsumerRecord<String, String> record) {
        var header = record.headers().lastHeader("eventId");
        return header == null ? null : new String(header.value(), java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        consumer.close();
    }
}
