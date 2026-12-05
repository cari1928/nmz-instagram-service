package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

/** Create post: persistence, outbox, idempotency, validation and concurrency. */
class PostCreateIT extends AbstractIT {

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }

    private int outboxFor(UUID postId) {
        return jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE aggregate_id = ?", Integer.class, postId);
    }

    @Test
    void createStoresThePostAndExactlyOneOutboxEvent() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID mediaId = ann.readyMedia();
        String key = UUID.randomUUID().toString();

        String body = ann.create(key, mediaId, "Sunset!").expectStatus().isCreated()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .returnResult(String.class).getResponseBody();

        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("PUBLISHED");
        UUID postId = UUID.fromString(JsonPath.read(body, "$.postId"));
        Map<String, Object> post = jdbc.queryForMap("SELECT * FROM posts WHERE id = ?", postId);
        assertThat(post).containsEntry("author_id", SeedUsers.ANN.id()).containsEntry("media_id", mediaId)
                .containsEntry("caption", "Sunset!").containsEntry("status", "PUBLISHED")
                .containsEntry("idempotency_key", UUID.fromString(key));
        assertThat(outboxFor(postId)).isEqualTo(1);
        Map<String, Object> event = jdbc.queryForMap(
                "SELECT type, payload->>'postId' AS post_id, payload->>'authorId' AS author_id, "
                        + "payload->>'createdAt' AS created_at FROM outbox_events WHERE aggregate_id = ?", postId);
        assertThat(event).containsEntry("type", "PostPublished").containsEntry("post_id", postId.toString())
                .containsEntry("author_id", SeedUsers.ANN.id().toString());
        Instant createdAt = ((java.sql.Timestamp) post.get("created_at")).toInstant();
        assertThat(Instant.parse((String) event.get("created_at"))).isEqualTo(createdAt);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT published FROM outbox_events WHERE aggregate_id = ?", Boolean.class, postId)).isTrue());
    }

    @Test
    void replayingTheSameKeyAndMediaReturnsTheOriginalPost() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID mediaId = ann.readyMedia();
        String key = UUID.randomUUID().toString();
        String first = ann.create(key, mediaId, "hi").expectStatus().isCreated().returnResult(String.class)
                .getResponseBody();

        String second = ann.create(key, mediaId, "hi").expectStatus().isOk().returnResult(String.class)
                .getResponseBody();

        assertThat((String) JsonPath.read(second, "$.postId")).isEqualTo(JsonPath.read(first, "$.postId"));
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("outbox_events")).isEqualTo(1);
    }

    @Test
    void conflictsLeaveNoExtraRows() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID media1 = ann.readyMedia();
        UUID media2 = ann.readyMedia();
        String key = UUID.randomUUID().toString();
        ann.create(key, media1, null).expectStatus().isCreated();

        ann.create(key, media2, null).expectStatus().isEqualTo(409);
        ann.create(UUID.randomUUID().toString(), media1, null).expectStatus().isEqualTo(409);

        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("outbox_events")).isEqualTo(1);
    }

    @Test
    void theIdempotencyKeyIsScopedToTheAuthor() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        String key = UUID.randomUUID().toString();

        ann.create(key, ann.readyMedia(), null).expectStatus().isCreated();
        bob.create(key, bob.readyMedia(), null).expectStatus().isCreated();

        assertThat(count("posts")).isEqualTo(2);
    }

    @Test
    void mediaChecks() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        UUID bobsMedia = bob.readyMedia();

        ann.create(UUID.randomUUID().toString(), bobsMedia, null).expectStatus().isNotFound();
        ann.create(UUID.randomUUID().toString(), ann.uploadingMedia(), null).expectStatus().isEqualTo(409);
        ann.create(UUID.randomUUID().toString(), UUID.randomUUID(), null).expectStatus().isNotFound();
        ann.createRaw(UUID.randomUUID().toString(), "{}").expectStatus().isBadRequest();
        assertThat(count("posts")).isZero();
    }

    @Test
    void validation() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID media = ann.readyMedia();
        MediaType problem = MediaType.APPLICATION_PROBLEM_JSON;

        ann.create(null, media, null).expectStatus().isBadRequest().expectHeader().contentTypeCompatibleWith(problem);
        ann.create("not-a-uuid", media, null).expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(problem);
        ann.create(UUID.randomUUID().toString(), media, "x".repeat(2201)).expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(problem);
        client.post().uri("/v1/posts").header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON).body("{\"mediaId\":\"" + media + "\"}").exchange()
                .expectStatus().isUnauthorized().expectHeader().contentTypeCompatibleWith(problem);
        assertThat(count("posts")).isZero();

        ann.create(UUID.randomUUID().toString(), media, "x".repeat(2200)).expectStatus().isCreated();
        ann.create(UUID.randomUUID().toString(), ann.readyMedia(), null).expectStatus().isCreated();
    }

    @Test
    void tenIdenticalCreatesProduceOnePost() throws Exception {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID media = ann.readyMedia();
        String key = UUID.randomUUID().toString();

        List<String[]> results = raceTen(i -> ann.create(key, media, "race"));

        assertThat(results).extracting(r -> r[0]).containsOnly("201", "200");
        assertThat(results.stream().filter(r -> r[0].equals("201"))).hasSize(1);
        assertThat(results.stream().map(r -> r[1]).distinct()).hasSize(1);
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("outbox_events")).isEqualTo(1);
    }

    @Test
    void tenDifferentKeysForTheSameMediaProduceOnePost() throws Exception {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID media = ann.readyMedia();

        List<String[]> results = raceTen(i -> ann.create(UUID.randomUUID().toString(), media, "race"));

        assertThat(results.stream().filter(r -> r[0].equals("201"))).hasSize(1);
        assertThat(results.stream().filter(r -> r[0].equals("409"))).hasSize(9);
        assertThat(count("posts")).isEqualTo(1);
        assertThat(count("outbox_events")).isEqualTo(1);
    }

    /** Runs ten calls released together by a latch; returns {status, postId or null} for each. */
    private List<String[]> raceTen(java.util.function.IntFunction<org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec> call)
            throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String[]>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            int n = i;
            futures.add(pool.submit(() -> {
                start.await();
                var result = call.apply(n).returnResult(String.class);
                String body = result.getResponseBody();
                String postId = result.getStatus().is2xxSuccessful() ? JsonPath.read(body, "$.postId") : null;
                return new String[] {String.valueOf(result.getStatus().value()), postId};
            }));
        }
        start.countDown();
        List<String[]> results = new ArrayList<>();
        for (Future<String[]> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();
        return results;
    }
}
