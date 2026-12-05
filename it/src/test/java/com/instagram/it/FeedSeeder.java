package com.instagram.it;

import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;

/** Writes entries straight into {@code feed:{userId}}, so a feed test needs no fan-out and no waiting. */
public class FeedSeeder {

    private final StringRedisTemplate redis;

    public FeedSeeder(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Adds one entry to a feed.
     *
     * @param userId the feed owner
     * @param postId the member
     * @param scoreMs the score, a post's creation time in epoch milliseconds
     */
    public void put(UUID userId, UUID postId, long scoreMs) {
        redis.opsForZSet().add(FeedReader.key(userId), postId.toString(), scoreMs);
    }
}
