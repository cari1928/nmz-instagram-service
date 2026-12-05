package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.jayway.jsonpath.JsonPath;

/** The feed through the real chain: post → outbox → Kafka → fan-out → Redis → {@code GET /v1/feed}. */
class FeedReadIT extends AbstractFeedIT {

    @Test
    void bobSeesAnnsPostWithTheExpectedShape() throws Exception {
        UUID postId = new PostFlow(client, auth, SeedUsers.ANN).newPost("Sunset!");
        barrier.awaitIdle();

        FeedClient.Page page = feed.feed(token(SeedUsers.BOB), null, null);

        assertThat(page.postIds()).containsExactly(postId.toString());
        assertThat(page.nextCursor()).isNull();
        String body = page.body();
        assertThat((String) JsonPath.read(body, "$.items[0].author.id")).isEqualTo(SeedUsers.ANN.id().toString());
        assertThat((String) JsonPath.read(body, "$.items[0].author.username")).isEqualTo("ann");
        assertThat((Object) JsonPath.read(body, "$.items[0].author.avatarUrl")).isNull();
        assertThat((String) JsonPath.read(body, "$.items[0].caption")).isEqualTo("Sunset!");
        assertThat((String) JsonPath.read(body, "$.items[0].createdAt")).isNotBlank();
        Map<String, Object> item = JsonPath.read(body, "$.items[0]");
        assertThat(item).doesNotContainKeys("status", "likeCount");
        HttpResponse<byte[]> download = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(JsonPath.read(body, "$.items[0].media.1080"))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(ImageFixtures.decode(download.body()).getWidth()).isEqualTo(1080);
    }

    @Test
    void annSeesHerOwnPostAndEveSeesNothing() {
        UUID postId = new PostFlow(client, auth, SeedUsers.ANN).newPost("mine");
        barrier.awaitIdle();

        assertThat(feed.feed(token(SeedUsers.ANN), null, null).postIds()).containsExactly(postId.toString());
        FeedClient.Page eve = feed.feed(token(SeedUsers.EVE), null, null);
        assertThat(eve.postIds()).isEmpty();
        assertThat(eve.nextCursor()).isNull();
    }

    @Test
    void threePostsComeBackNewestFirst() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID p1 = ann.newPost("1");
        UUID p2 = ann.newPost("2");
        UUID p3 = ann.newPost("3");
        barrier.awaitIdle();

        assertThat(feed.feed(token(SeedUsers.BOB), null, null).postIds())
                .containsExactly(p3.toString(), p2.toString(), p1.toString());
    }

    @Test
    void errors() {
        String bob = token(SeedUsers.BOB);
        MediaType problem = MediaType.APPLICATION_PROBLEM_JSON;
        String wrongFormat = Base64.getUrlEncoder().withoutPadding().encodeToString("hello".getBytes());

        feed.raw(null, "").expectStatus().isUnauthorized().expectHeader().contentTypeCompatibleWith(problem);
        feed.raw(bob, "limit=0").expectStatus().isBadRequest().expectHeader().contentTypeCompatibleWith(problem);
        feed.raw(bob, "limit=-1").expectStatus().isBadRequest().expectHeader().contentTypeCompatibleWith(problem);
        feed.raw(bob, "cursor=garbage").expectStatus().isBadRequest().expectHeader().contentTypeCompatibleWith(problem);
        feed.raw(bob, "cursor=" + wrongFormat).expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(problem);
    }
}
