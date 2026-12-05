package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;

/** {@code GET /v1/posts/{id}}: content, cache-aside and visibility. */
class PostReadIT extends AbstractIT {

    @Test
    void bobReadsAnnsPostWithAWorkingMediaUrl() throws Exception {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        UUID postId = ann.newPost("Sunset!");

        String body = bob.read(postId.toString()).expectStatus().isOk().returnResult(String.class).getResponseBody();

        assertThat((String) JsonPath.read(body, "$.postId")).isEqualTo(postId.toString());
        assertThat((String) JsonPath.read(body, "$.author.username")).isEqualTo("ann");
        assertThat((String) JsonPath.read(body, "$.author.id")).isEqualTo(SeedUsers.ANN.id().toString());
        assertThat((Object) JsonPath.read(body, "$.author.avatarUrl")).isNull();
        assertThat((String) JsonPath.read(body, "$.caption")).isEqualTo("Sunset!");
        assertThat((String) JsonPath.read(body, "$.status")).isEqualTo("PUBLISHED");
        assertThat((String) JsonPath.read(body, "$.createdAt")).isNotBlank();
        HttpResponse<byte[]> download = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(JsonPath.read(body, "$.media.1080"))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(ImageFixtures.decode(download.body()).getWidth()).isEqualTo(1080);
    }

    @Test
    void readsAreServedFromTheCacheUntilItsKeyIsDeleted() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("before");
        String key = "post:" + postId;
        assertThat(redis.hasKey(key)).isFalse();

        ann.read(postId.toString()).expectStatus().isOk();

        assertThat(redis.getExpire(key)).isBetween(1L, 600L);
        jdbc.update("UPDATE posts SET caption = 'after' WHERE id = ?", postId);
        assertThat(caption(ann, postId)).isEqualTo("before");
        redis.delete(key);
        assertThat(caption(ann, postId)).isEqualTo("after");
    }

    @Test
    void deletedPostsAreNotFoundAndProcessingOnesAreVisibleOnlyToTheirAuthor() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);
        UUID deleted = ann.newPost(null);
        UUID processing = ann.newPost(null);
        jdbc.update("UPDATE posts SET status = 'DELETED' WHERE id = ?", deleted);
        jdbc.update("UPDATE posts SET status = 'PROCESSING' WHERE id = ?", processing);
        redis.delete("post:" + deleted);
        redis.delete("post:" + processing);

        ann.read(deleted.toString()).expectStatus().isNotFound();
        bob.read(processing.toString()).expectStatus().isNotFound();
        ann.read(processing.toString()).expectStatus().isOk();
    }

    @Test
    void unknownMalformedAndUnauthenticatedReads() {
        PostFlow bob = new PostFlow(client, auth, SeedUsers.BOB);

        bob.read(UUID.randomUUID().toString()).expectStatus().isNotFound();
        bob.read("not-a-uuid").expectStatus().isBadRequest();
        auth.get("/v1/posts/" + UUID.randomUUID(), null).expectStatus().isUnauthorized();
    }

    private String caption(PostFlow reader, UUID postId) {
        return JsonPath.read(reader.read(postId.toString()).expectStatus().isOk().returnResult(String.class)
                .getResponseBody(), "$.caption");
    }
}
