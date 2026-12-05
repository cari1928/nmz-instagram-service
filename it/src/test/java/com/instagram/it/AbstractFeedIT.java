package com.instagram.it;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

import com.instagram.it.SeedUsers.SeedUser;

/** Shared setup of the feed ITs: helpers and builders for posts that are also entries of a feed. */
abstract class AbstractFeedIT extends AbstractIT {

    /** An hour ago, so posts made through the API during a test are newer than the seeded ones. */
    protected static final Instant BASE = Instant.now().minus(1, ChronoUnit.HOURS).truncatedTo(ChronoUnit.MILLIS);

    @Autowired
    protected FanoutBarrier barrier;

    protected FeedClient feed;
    protected FeedSeeder seeder;
    protected FeedReader redisFeed;

    @BeforeEach
    void setUpFeedHelpers() {
        feed = new FeedClient(auth);
        seeder = new FeedSeeder(redis);
        redisFeed = new FeedReader(redis);
    }

    protected String token(SeedUser user) {
        return auth.login(user);
    }

    /** Inserts a published post by SQL and puts it in the feed of {@code owner} with a matching score. */
    protected UUID seedPost(SeedUser owner, SeedUser author, Instant createdAt) {
        return seedPost(owner, author, createdAt, "PUBLISHED");
    }

    protected UUID seedPost(SeedUser owner, SeedUser author, Instant createdAt, String status) {
        UUID id = BulkPosts.insert(jdbc, author.id(), "c-" + createdAt.toEpochMilli(), createdAt, status);
        seeder.put(owner.id(), id, createdAt.toEpochMilli());
        return id;
    }

    /** {@code count} published posts of {@code author}, one millisecond apart starting at {@code from}. */
    protected List<UUID> seedPosts(SeedUser owner, SeedUser author, Instant from, int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            ids.add(seedPost(owner, author, from.plusMillis(i)));
        }
        return ids;
    }

    /** The ids newest first, as strings (the order the feed returns when scores differ). */
    protected static List<String> newestFirst(List<UUID> oldestFirst) {
        List<String> ids = new ArrayList<>(oldestFirst.stream().map(UUID::toString).toList());
        java.util.Collections.reverse(ids);
        return ids;
    }
}
