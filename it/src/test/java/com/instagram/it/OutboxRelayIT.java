package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

/** The relay publishes outbox rows to the {@code post-published} topic. The relay is on in every IT. */
class OutboxRelayIT extends AbstractIT {

    private static final Duration WAIT = Duration.ofSeconds(10);

    private boolean published(UUID eventId) {
        return jdbc.queryForObject("SELECT published FROM outbox_events WHERE id = ?", Boolean.class, eventId);
    }

    /** The post id of a record, or null for foreign messages (other tests leave garbage on the topic). */
    private static String postIdOf(ConsumerRecord<String, String> record) {
        try {
            return JsonPath.read(record.value(), "$.postId");
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Test
    void aPostIsDeliveredWithKeyPayloadAndEventIdHeader() {
        UUID postId = new PostFlow(client, auth, SeedUsers.ANN).newPost("hi");
        UUID eventId = jdbc.queryForObject("SELECT id FROM outbox_events WHERE aggregate_id = ?", UUID.class, postId);

        try (TopicReader topic = new TopicReader()) {
            List<ConsumerRecord<String, String>> records = topic.await(r -> postId.toString().equals(postIdOf(r)), 1);

            assertThat(records).hasSize(1);
            ConsumerRecord<String, String> record = records.get(0);
            assertThat(record.key()).isEqualTo(SeedUsers.ANN.id().toString());
            assertThat((String) JsonPath.read(record.value(), "$.authorId")).isEqualTo(SeedUsers.ANN.id().toString());
            assertThat((String) JsonPath.read(record.value(), "$.createdAt")).isNotBlank();
            assertThat(TopicReader.eventId(record)).isEqualTo(eventId.toString());
        }
        await().atMost(WAIT).untilAsserted(() -> assertThat(published(eventId)).isTrue());
    }

    @Test
    void postsOfOneAuthorArriveInOrderOnOnePartition() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        List<String> created = IntStream.range(0, 5).mapToObj(i -> ann.newPost("n" + i).toString()).toList();
        String bobsPost = bob.newPost("bob").toString();

        try (TopicReader topic = new TopicReader()) {
            List<ConsumerRecord<String, String>> annsRecords = topic.await(r -> postIdOf(r) != null && created.contains(postIdOf(r)), 5);
            assertThat(annsRecords.stream().map(OutboxRelayIT::postIdOf)).containsExactlyElementsOf(created);
            assertThat(annsRecords.stream().map(ConsumerRecord::partition).distinct()).hasSize(1);
        }
        try (TopicReader topic = new TopicReader()) {
            List<ConsumerRecord<String, String>> bobs = topic.await(r -> bobsPost.equals(postIdOf(r)), 1);
            assertThat(bobs).hasSize(1);
            assertThat(bobs.get(0).key()).isEqualTo(SeedUsers.BOB.id().toString());
        }
    }

    @Test
    void twentyFiveRowsAreAllPublishedExactlyOnce() {
        List<UUID> ids = IntStream.range(0, 25).mapToObj(i -> UUID.randomUUID()).toList();
        for (UUID id : ids) {
            jdbc.update("INSERT INTO outbox_events (id, aggregate_id, type, payload) VALUES (?, ?, 'PostPublished', ?::jsonb)",
                    id, UUID.randomUUID(), "{\"postId\":\"%s\",\"authorId\":\"%s\",\"createdAt\":\"2026-12-05T10:00:00Z\"}"
                            .formatted(UUID.randomUUID(), SeedUsers.ANN.id()));
        }
        Set<String> mine = ids.stream().map(UUID::toString).collect(Collectors.toSet());

        try (TopicReader topic = new TopicReader()) {
            List<ConsumerRecord<String, String>> records = topic.await(r -> r.headers().lastHeader("eventId") != null && mine.contains(TopicReader.eventId(r)), 25);

            assertThat(records.stream().map(TopicReader::eventId)).hasSize(25).doesNotHaveDuplicates()
                    .containsExactlyInAnyOrderElementsOf(mine);
        }
        await().atMost(WAIT).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM outbox_events WHERE published = false", Integer.class)).isZero());
    }

    /** Documents known behavior: an unpublishable row blocks the rows behind it until it is removed. */
    @Test
    void anUnknownTypeRowBlocksTheRowsBehindItUntilRemoved() {
        UUID poison = UUID.randomUUID();
        UUID valid = UUID.randomUUID();
        jdbc.update("INSERT INTO outbox_events (id, aggregate_id, type, payload, created_at) VALUES (?, ?, 'Mystery', '{}'::jsonb, now() - interval '1 minute')",
                poison, UUID.randomUUID());
        jdbc.update("INSERT INTO outbox_events (id, aggregate_id, type, payload) VALUES (?, ?, 'PostPublished', ?::jsonb)",
                valid, UUID.randomUUID(), "{\"postId\":\"%s\",\"authorId\":\"%s\",\"createdAt\":\"2026-12-05T10:00:00Z\"}"
                        .formatted(UUID.randomUUID(), SeedUsers.ANN.id()));

        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(published(poison) || published(valid)).isFalse());

        jdbc.update("DELETE FROM outbox_events WHERE id = ?", poison);
        await().atMost(WAIT).untilAsserted(() -> assertThat(published(valid)).isTrue());
    }
}
