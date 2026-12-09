package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.jayway.jsonpath.JsonPath;

/** {@code PATCH /v1/posts/{id}}: authorization, validation, cache eviction and concurrency. */
class PostUpdateIT extends AbstractFeedIT {

    private static String body(String caption) {
        return "{\"caption\":\"%s\"}".formatted(caption);
    }

    private String caption(PostFlow viewer, UUID postId) {
        return JsonPath.read(viewer.read(postId.toString()).expectStatus().isOk().returnResult(String.class)
                .getResponseBody(), "$.caption");
    }

    private String storedCaption(UUID postId) {
        return jdbc.queryForObject("SELECT caption FROM posts WHERE id = ?", String.class, postId);
    }

    private static void assertProblem(ResponseSpec spec, int status) {
        spec.expectStatus().isEqualTo(status).expectHeader().contentTypeCompatibleWith("application/problem+json");
    }

    @Test
    void authorUpdatesCaptionAndEveryReadShowsIt() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("before");
        assertThat(caption(ann, postId)).isEqualTo("before");
        assertThat(redis.hasKey("post:" + postId)).isTrue();

        String response = ann.updateCaption(postId.toString(), body("after")).expectStatus().isNoContent()
                .returnResult(String.class).getResponseBody();

        assertThat(response).isNullOrEmpty();
        assertThat(redis.hasKey("post:" + postId)).isFalse();
        assertThat(caption(ann, postId)).isEqualTo("after");
        String list = ann.list(SeedUsers.ANN.id().toString(), "").expectStatus().isOk().returnResult(String.class)
                .getResponseBody();
        assertThat((String) JsonPath.read(list, "$.items[0].caption")).isEqualTo("after");
    }

    @Test
    void aFollowersFeedShowsTheNewCaption() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = seedPost(SeedUsers.BOB, SeedUsers.ANN, BASE);
        String bob = token(SeedUsers.BOB);
        assertThat((String) JsonPath.read(feed.feed(bob, null, null).body(), "$.items[0].caption"))
                .isEqualTo("c-" + BASE.toEpochMilli());
        assertThat(redis.hasKey("post:" + postId)).isTrue();

        ann.updateCaption(postId.toString(), body("edited")).expectStatus().isNoContent();

        assertThat((String) JsonPath.read(feed.feed(bob, null, null).body(), "$.items[0].caption"))
                .isEqualTo("edited");
    }

    @Test
    void emptyStringIsAccepted() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("before");

        ann.updateCaption(postId.toString(), body("")).expectStatus().isNoContent();

        assertThat(caption(ann, postId)).isEmpty();
    }

    @Test
    void captionLengthLimit() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("before");

        ann.updateCaption(postId.toString(), body("a".repeat(2200))).expectStatus().isNoContent();
        assertProblem(ann.updateCaption(postId.toString(), body("a".repeat(2201))), 400);
        ann.updateCaption(postId.toString(), body("😀".repeat(1100))).expectStatus().isNoContent();
        assertProblem(ann.updateCaption(postId.toString(), body("😀".repeat(1101))), 400);
        assertThat(storedCaption(postId)).isEqualTo("😀".repeat(1100));
    }

    @Test
    void nullMissingAndNonStringCaptionAreBadRequests() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        String id = ann.newPost("before").toString();

        for (String json : List.of("{\"caption\":null}", "{}")) {
            assertProblem(ann.updateCaption(id, json), 400);
        }
        String detail = ann.updateCaption(id, "{}").returnResult(String.class).getResponseBody();
        assertThat((String) JsonPath.read(detail, "$.detail")).isEqualTo("caption cannot be null");
        assertProblem(ann.updateCaptionWithoutBody(id), 400);
        assertProblem(ann.updateCaption(id, "{\"caption\":[1]}"), 400);
        assertProblem(ann.updateCaption(id, "{bad json"), 400);
        assertProblem(ann.updateCaption("not-a-uuid", body("x")), 400);
        assertThat(storedCaption(UUID.fromString(id))).isEqualTo("before");
    }

    @Test
    void noTokenIsUnauthorized() {
        client.patch().uri("/v1/posts/" + UUID.randomUUID()).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body(body("x")).exchange().expectStatus().isUnauthorized();
    }

    @Test
    void onlyTheAuthorCanEditAPublishedPost() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        UUID postId = ann.newPost("mine");

        assertProblem(bob.updateCaption(postId.toString(), body("hacked")), 403);

        assertThat(storedCaption(postId)).isEqualTo("mine");
    }

    @Test
    void hiddenAndMissingPostsAreNotFound() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        UUID deleted = ann.newPost("d");
        UUID processing = ann.newPost("p");
        jdbc.update("UPDATE posts SET status = 'DELETED' WHERE id = ?", deleted);
        jdbc.update("UPDATE posts SET status = 'PROCESSING' WHERE id = ?", processing);
        redis.delete("post:" + deleted);
        redis.delete("post:" + processing);

        assertProblem(ann.updateCaption(UUID.randomUUID().toString(), body("x")), 404);
        assertProblem(ann.updateCaption(deleted.toString(), body("x")), 404);
        assertProblem(bob.updateCaption(deleted.toString(), body("x")), 404);
        assertProblem(bob.updateCaption(processing.toString(), body("x")), 404);
        ann.updateCaption(processing.toString(), body("mine")).expectStatus().isNoContent();

        assertThat(storedCaption(deleted)).isEqualTo("d");
        assertThat(storedCaption(processing)).isEqualTo("mine");
    }

    @Test
    void concurrentEditsApplyOneAfterTheOther() throws Exception {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("start");
        ann.read(postId.toString()).expectStatus().isOk();
        ExecutorService pool = Executors.newFixedThreadPool(10);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String json = body("c" + i);
            futures.add(pool.submit(() -> {
                start.await();
                return ann.updateCaption(postId.toString(), json).returnResult(String.class).getStatus().value();
            }));
        }
        start.countDown();
        for (Future<Integer> f : futures) {
            assertThat(f.get()).isEqualTo(204);
        }
        pool.shutdown();

        String stored = storedCaption(postId);
        assertThat(stored).matches("c[0-9]");
        assertThat(caption(ann, postId)).isEqualTo(stored);
    }
}
