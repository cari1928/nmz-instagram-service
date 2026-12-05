package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.instagram.it.SeedUsers.SeedUser;

/** Post created → outbox relay → Kafka → fan-out consumer → Redis feeds. */
class FanoutFeedIT extends AbstractIT {

    @Autowired
    private FanoutBarrier barrier;

    private FeedReader feeds;
    private FollowHelper follows;

    @org.junit.jupiter.api.BeforeEach
    void setUpHelpers() {
        feeds = new FeedReader(redis);
        follows = new FollowHelper(auth, jdbc);
    }

    private UUID post(SeedUser author) {
        return new PostFlow(client, auth, author).newPost("p");
    }

    private Set<String> keysOf(SeedUser... users) {
        return java.util.Arrays.stream(users).map(u -> FeedReader.key(u.id())).collect(Collectors.toSet());
    }

    private long createdAtMillis(UUID postId) {
        return jdbc.queryForObject("SELECT round(extract(epoch from created_at) * 1000)::bigint FROM posts WHERE id = ?",
                Long.class, postId);
    }

    @Test
    void aPostReachesEveryFollowerAndTheAuthorButNobodyElse() {
        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();

        for (SeedUser u : List.of(SeedUsers.BOB, SeedUsers.CARA, SeedUsers.DAN, SeedUsers.FINN, SeedUsers.ANN)) {
            assertThat(feeds.postIds(u.id())).as(u.username()).containsExactly(postId.toString());
        }
        assertThat(feeds.feedKeys()).isEqualTo(keysOf(SeedUsers.ANN, SeedUsers.BOB, SeedUsers.CARA, SeedUsers.DAN,
                SeedUsers.FINN));
        assertThat(redis.type("feed:" + SeedUsers.BOB.id()).code()).isEqualTo("zset");
    }

    @Test
    void theScoreIsTheCreationTimeInMilliseconds() {
        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();

        long expected = createdAtMillis(postId);
        for (SeedUser u : List.of(SeedUsers.BOB, SeedUsers.ANN)) {
            assertThat(feeds.feed(u.id())).singleElement().satisfies(e -> {
                assertThat(e.postId()).isEqualTo(postId.toString());
                assertThat(e.score()).isEqualTo(expected);
            });
        }
    }

    @Test
    void threePostsComeBackNewestFirstFromEveryFeed() {
        UUID p1 = post(SeedUsers.ANN);
        UUID p2 = post(SeedUsers.ANN);
        UUID p3 = post(SeedUsers.ANN);
        barrier.awaitIdle();

        for (SeedUser u : List.of(SeedUsers.BOB, SeedUsers.CARA, SeedUsers.DAN, SeedUsers.FINN, SeedUsers.ANN)) {
            assertThat(feeds.postIds(u.id())).as(u.username())
                    .containsExactly(p3.toString(), p2.toString(), p1.toString());
        }
    }

    @Test
    void followingIsDirectional() {
        UUID bobsPost = post(SeedUsers.BOB);
        barrier.awaitIdle();

        assertThat(feeds.postIds(SeedUsers.ANN.id())).containsExactly(bobsPost.toString());
        assertThat(feeds.postIds(SeedUsers.BOB.id())).containsExactly(bobsPost.toString());
        assertThat(feeds.feedKeys()).isEqualTo(keysOf(SeedUsers.ANN, SeedUsers.BOB));
    }

    @Test
    void anAuthorWithoutFollowersOnlyGetsTheirOwnFeed() {
        UUID evesPost = post(SeedUsers.EVE);
        barrier.awaitIdle();

        assertThat(feeds.feedKeys()).isEqualTo(keysOf(SeedUsers.EVE));
        assertThat(feeds.postIds(SeedUsers.EVE.id())).containsExactly(evesPost.toString());
    }

    @Test
    void theFollowersAreReadWhenTheEventIsProcessed() {
        UUID before = post(SeedUsers.ANN);
        barrier.awaitIdle();
        String eve = auth.login(SeedUsers.EVE);

        follows.follow(eve, SeedUsers.ANN.id()).expectStatus().isOk();
        UUID whileFollowing = post(SeedUsers.ANN);
        barrier.awaitIdle();
        assertThat(feeds.postIds(SeedUsers.EVE.id())).containsExactly(whileFollowing.toString());

        follows.unfollow(eve, SeedUsers.ANN.id()).expectStatus().is2xxSuccessful();
        UUID after = post(SeedUsers.ANN);
        barrier.awaitIdle();
        assertThat(feeds.postIds(SeedUsers.EVE.id())).containsExactly(whileFollowing.toString())
                .doesNotContain(before.toString(), after.toString());
    }

    @Test
    void interleavedAuthorsFollowTheFollowGraph() {
        UUID a1 = post(SeedUsers.ANN);
        UUID b1 = post(SeedUsers.BOB);
        UUID a2 = post(SeedUsers.ANN);
        UUID b2 = post(SeedUsers.BOB);
        barrier.awaitIdle();

        List<String> all = List.of(b2.toString(), a2.toString(), b1.toString(), a1.toString());
        assertThat(feeds.postIds(SeedUsers.ANN.id())).containsExactlyElementsOf(all);
        assertThat(feeds.postIds(SeedUsers.BOB.id())).containsExactlyElementsOf(all);
        for (SeedUser u : List.of(SeedUsers.CARA, SeedUsers.DAN, SeedUsers.FINN)) {
            assertThat(feeds.postIds(u.id())).as(u.username()).containsExactly(a2.toString(), a1.toString());
        }
        assertThat(feeds.feedKeys()).doesNotContain(FeedReader.key(SeedUsers.EVE.id()));
    }

    @Test
    void redeliveringTheSameMessageDoesNotDuplicateAnything() {
        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();
        String payload = jdbc.queryForObject("SELECT payload::text FROM outbox_events WHERE aggregate_id = ?",
                String.class, postId);

        try (TopicWriter writer = new TopicWriter()) {
            for (int i = 0; i < 5; i++) {
                writer.send(SeedUsers.ANN.id().toString(), payload);
            }
        }
        barrier.awaitIdle();

        for (SeedUser u : List.of(SeedUsers.BOB, SeedUsers.CARA, SeedUsers.DAN, SeedUsers.FINN, SeedUsers.ANN)) {
            assertThat(redis.opsForZSet().zCard(FeedReader.key(u.id()))).as(u.username()).isEqualTo(1L);
        }
    }

    @Test
    void aFullFeedIsTrimmedToItsNewest800() {
        String bobFeed = FeedReader.key(SeedUsers.BOB.id());
        for (int i = 0; i < 800; i++) {
            redis.opsForZSet().add(bobFeed, "dummy" + i, i);
        }

        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();

        assertThat(redis.opsForZSet().zCard(bobFeed)).isEqualTo(800L);
        assertThat(redis.opsForZSet().score(bobFeed, postId.toString())).isNotNull();
        assertThat(redis.opsForZSet().score(bobFeed, "dummy0")).isNull();
        assertThat(redis.opsForZSet().score(bobFeed, "dummy1")).isNotNull();
    }

    @Test
    void badMessagesAreSkippedAndTheNextValidPostIsStillFannedOut() {
        try (TopicWriter writer = new TopicWriter()) {
            writer.send(SeedUsers.ANN.id().toString(), "this is not json");
            writer.send(SeedUsers.ANN.id().toString(), "{\"authorId\":\"%s\",\"createdAt\":\"2026-12-05T10:00:00Z\"}"
                    .formatted(SeedUsers.ANN.id()));
        }

        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();

        assertThat(feeds.postIds(SeedUsers.BOB.id())).containsExactly(postId.toString());
        assertThat(barrier.lag()).isZero();
    }

    @Test
    void twoThousandFollowersTwoFullPagesAndAnEmptyThird() {
        assertFanOutTo(2000);
    }

    @Test
    void twentyFiveHundredFollowersLastPageIsPartial() {
        assertFanOutTo(2500);
    }

    private void assertFanOutTo(int followers) {
        int existing = jdbc.queryForObject("SELECT count(*) FROM follows WHERE followee_id = ?", Integer.class,
                SeedUsers.ANN.id());
        new BulkFollowers(jdbc).addFollowers(SeedUsers.ANN.id(), followers - existing);

        UUID postId = post(SeedUsers.ANN);
        barrier.awaitIdle();

        Set<String> keys = feeds.feedKeys();
        assertThat(keys).hasSize(followers + 1);
        List<Long> sizes = keys.stream().map(k -> redis.opsForZSet().zCard(k)).distinct().toList();
        assertThat(sizes).containsExactly(1L);
        assertThat(feeds.postIds(SeedUsers.ANN.id())).containsExactly(postId.toString());
    }
}
