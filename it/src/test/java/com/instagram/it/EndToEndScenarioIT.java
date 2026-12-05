package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.instagram.it.SeedUsers.SeedUser;
import com.jayway.jsonpath.JsonPath;

/** The scenario the project started from: A uploads a picture and posts it, and it reaches B's feed. HTTP only. */
class EndToEndScenarioIT extends AbstractFeedIT {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @AfterEach
    void consistencyCheck() {
        barrier.awaitIdle();
        follows.assertCountersMatchFollows();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbox_events WHERE published = false", Integer.class))
                .as("unpublished outbox rows").isZero();
        assertThat(barrier.lag()).as("fanout consumer lag").isZero();
        for (String key : redis.keys("feed:*")) {
            List<String> members = new ArrayList<>(redis.opsForZSet().range(key, 0, -1));
            assertThat(members).as(key).doesNotHaveDuplicates();
            for (String id : members) {
                assertThat(jdbc.queryForObject("SELECT count(*) FROM posts WHERE id = ?::uuid", Integer.class, id))
                        .as("%s member %s exists in posts", key, id).isEqualTo(1);
            }
        }
    }

    @Test
    void annsUploadReachesHerFollowersAndFollowChangesAreReflected() throws Exception {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        UUID postId = ann.newPost("Sunset!");
        String bob = token(SeedUsers.BOB);

        FeedClient.Page page = awaitFeed(bob, 1);
        assertThat(page.postIds()).containsExactly(postId.toString());
        String body = page.body();
        assertThat((String) JsonPath.read(body, "$.items[0].author.username")).isEqualTo("ann");
        assertThat((String) JsonPath.read(body, "$.items[0].caption")).isEqualTo("Sunset!");
        assertThat((String) JsonPath.read(body, "$.items[0].createdAt")).isNotBlank();
        HttpResponse<byte[]> image = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(JsonPath.read(body, "$.items[0].media.1080"))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(image.statusCode()).isEqualTo(200);
        var decoded = ImageFixtures.decode(image.body());
        assertThat(decoded.getWidth()).isEqualTo(1080);
        assertThat(decoded.getHeight()).isEqualTo(810);

        barrier.awaitIdle();
        for (SeedUser u : List.of(SeedUsers.ANN, SeedUsers.CARA, SeedUsers.DAN, SeedUsers.FINN)) {
            assertThat(feed.feed(token(u), null, null).postIds()).as(u.username()).containsExactly(postId.toString());
        }
        assertThat(feed.feed(token(SeedUsers.EVE), null, null).postIds()).isEmpty();

        assertThat((List<String>) JsonPath.read(ann.list(SeedUsers.ANN.id().toString(), "").expectStatus().isOk()
                .returnResult(String.class).getResponseBody(), "$.items[*].postId")).containsExactly(postId.toString());
        ann.read(postId.toString()).expectStatus().isOk();

        // bob unfollows and follows again
        follows.unfollow(bob, SeedUsers.ANN.id()).expectStatus().is2xxSuccessful();
        assertThat(feed.feed(bob, null, null).postIds()).isEmpty();
        assertThat(followerCount(bob, SeedUsers.ANN)).isEqualTo(SeedUsers.ANN.followerCount() - 1);
        follows.follow(bob, SeedUsers.ANN.id()).expectStatus().isOk();
        assertThat(feed.feed(bob, null, null).postIds()).containsExactly(postId.toString());
        assertThat(followerCount(bob, SeedUsers.ANN)).isEqualTo(SeedUsers.ANN.followerCount());

        // eve follows: no backfill, then only the new post
        String eve = token(SeedUsers.EVE);
        follows.follow(eve, SeedUsers.ANN.id()).expectStatus().isOk();
        barrier.awaitIdle();
        assertThat(feed.feed(eve, null, null).postIds()).isEmpty();

        UUID media = ann.readyMedia();
        String key = UUID.randomUUID().toString();
        String created = ann.create(key, media, "second").expectStatus().isCreated().returnResult(String.class)
                .getResponseBody();
        UUID second = UUID.fromString(JsonPath.read(created, "$.postId"));
        awaitFeed(eve, 1);
        barrier.awaitIdle();
        assertThat(feed.feed(eve, null, null).postIds()).containsExactly(second.toString());
        assertThat(feed.feed(bob, null, null).postIds()).containsExactly(second.toString(), postId.toString());

        String replay = ann.create(key, media, "second").expectStatus().isOk().returnResult(String.class)
                .getResponseBody();
        assertThat((String) JsonPath.read(replay, "$.postId")).isEqualTo(second.toString());
        barrier.awaitIdle();
        assertThat(feed.feed(bob, null, null).postIds()).containsExactly(second.toString(), postId.toString());
    }

    @Test
    void aBrandNewUserFollowsAndPosts() {
        String registered = auth.post("/v1/auth/register",
                "{\"username\":\"zed\",\"email\":\"zed@example.com\",\"password\":\"secret123\"}")
                .expectStatus().isCreated().returnResult(String.class).getResponseBody();
        UUID zedId = UUID.fromString(JsonPath.read(registered, "$.userId"));
        String zed = auth.loginWith("zed@example.com", "secret123");
        follows.follow(zed, SeedUsers.ANN.id()).expectStatus().isOk();

        UUID annsPost = new PostFlow(client, auth, SeedUsers.ANN).newPost("hello zed");
        assertThat(awaitFeed(zed, 1).postIds()).containsExactly(annsPost.toString());

        UUID zedsPost = createAs(zed, "zed here");
        awaitFeed(zed, 2);
        barrier.awaitIdle();
        assertThat(feed.feed(zed, null, null).postIds()).containsExactly(zedsPost.toString(), annsPost.toString());
        assertThat(feed.feed(token(SeedUsers.ANN), null, null).postIds()).containsExactly(annsPost.toString());

        follows.follow(token(SeedUsers.ANN), zedId).expectStatus().isOk();
        UUID zedsSecond = createAs(zed, "again");
        await().atMost(WAIT).untilAsserted(() -> assertThat(feed.feed(token(SeedUsers.ANN), null, null).postIds())
                .contains(zedsSecond.toString()));
        assertThat(followerCount(zed, SeedUsers.ANN)).isEqualTo(SeedUsers.ANN.followerCount() + 1);
        assertThat(followerCount(zed, zedId)).isEqualTo(1);
    }

    @Test
    void severalAuthorsInterleavedRespectFollowsAndOrder() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        PostFlow bobFlow = new PostFlow(client, auth, SeedUsers.BOB);
        PostFlow cara = new PostFlow(client, auth, SeedUsers.CARA);
        List<UUID> posted = new ArrayList<>();
        posted.add(ann.newPost("a1"));
        posted.add(bobFlow.newPost("b1"));
        posted.add(cara.newPost("c1"));
        posted.add(ann.newPost("a2"));
        posted.add(bobFlow.newPost("b2"));
        posted.add(cara.newPost("c2"));
        barrier.awaitIdle();
        List<String> a = List.of(posted.get(0), posted.get(3)).stream().map(UUID::toString).toList();
        List<String> b = List.of(posted.get(1), posted.get(4)).stream().map(UUID::toString).toList();
        List<String> c = List.of(posted.get(2), posted.get(5)).stream().map(UUID::toString).toList();

        assertThat(feed.walk(token(SeedUsers.BOB), null).postIds()).containsExactlyElementsOf(newestOf(posted, a, b, c));
        assertThat(feed.walk(token(SeedUsers.CARA), null).postIds()).containsExactlyElementsOf(newestOf(posted, a, c));
        assertThat(feed.walk(token(SeedUsers.ANN), null).postIds()).containsExactlyElementsOf(newestOf(posted, a, b));
        assertThat(feed.walk(token(SeedUsers.EVE), null).postIds()).isEmpty();
    }

    @Test
    void aBurstOfTenReachesEveryFollowerOnceNewestFirst() {
        PostFlow ann = new PostFlow(client, auth, SeedUsers.ANN);
        byte[] small = ImageFixtures.jpeg(200, 150);
        List<UUID> posted = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            UUID media = new MediaFlow(client, token(SeedUsers.ANN)).run("image/jpeg", small).id();
            posted.add(ann.createOk(media, "burst " + i));
        }
        await().atMost(Duration.ofSeconds(20)).untilAsserted(
                () -> assertThat(feed.feed(token(SeedUsers.BOB), 50, null).postIds()).hasSize(10));
        barrier.awaitIdle();
        List<String> expected = newestFirst(posted);

        assertThat(feed.walk(token(SeedUsers.BOB), 3).postIds()).containsExactlyElementsOf(expected);
        assertThat(feed.walk(token(SeedUsers.CARA), 3).postIds()).containsExactlyElementsOf(expected);
        assertThat(feed.walk(token(SeedUsers.DAN), 3).postIds()).containsExactlyElementsOf(expected);
    }

    private FeedClient.Page awaitFeed(String token, int size) {
        FeedClient.Page[] last = new FeedClient.Page[1];
        await().atMost(WAIT).untilAsserted(() -> {
            last[0] = feed.feed(token, null, null);
            assertThat(last[0].postIds()).hasSize(size);
        });
        return last[0];
    }

    private UUID createAs(String token, String caption) {
        UUID media = new MediaFlow(client, token).run("image/jpeg", ImageFixtures.jpeg(2000, 1500)).id();
        String body = client.post().uri("/v1/posts").headers(h -> {
            h.setBearerAuth(token);
            h.set("Idempotency-Key", UUID.randomUUID().toString());
        }).contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .body("{\"mediaId\":\"%s\",\"caption\":\"%s\"}".formatted(media, caption)).exchange()
                .expectStatus().isCreated().returnResult(String.class).getResponseBody();
        return UUID.fromString(JsonPath.read(body, "$.postId"));
    }

    private int followerCount(String token, SeedUser user) {
        return followerCount(token, user.id());
    }

    private int followerCount(String token, UUID userId) {
        return JsonPath.read(auth.get("/v1/users/" + userId, token).expectStatus().isOk()
                .returnResult(String.class).getResponseBody(), "$.followerCount");
    }

    @SafeVarargs
    private static List<String> newestOf(List<UUID> chronological, List<String>... groups) {
        List<String> wanted = new ArrayList<>();
        for (List<String> g : groups) {
            wanted.addAll(g);
        }
        List<String> out = new ArrayList<>();
        for (int i = chronological.size() - 1; i >= 0; i--) {
            if (wanted.contains(chronological.get(i).toString())) {
                out.add(chronological.get(i).toString());
            }
        }
        return out;
    }
}
