package com.instagram.fanout.service.helpers;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.UUID;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** Feeds as Redis sorted sets {@code feed:{userId}}, written in one pipeline per call. */
@Component
public class RedisFeedStore implements FeedStore {

    private final StringRedisTemplate redis;

    public RedisFeedStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Builds the Redis key of a user's feed.
     *
     * @param userId the feed owner
     * @return {@code feed:{userId}}
     */
    public static String key(UUID userId) {
        return "feed:" + userId;
    }

    @Override
    public void addAndTrim(Collection<UUID> userIds, UUID postId, long score, int maxSize) {
        if (userIds.isEmpty()) {
            return;
        }
        byte[] member = postId.toString().getBytes(StandardCharsets.UTF_8);
        redis.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            for (UUID userId : userIds) {
                byte[] feed = key(userId).getBytes(StandardCharsets.UTF_8);
                connection.zSetCommands().zAdd(feed, score, member);
                // keep the newest maxSize entries: drop ranks 0 .. -(maxSize + 1) (lowest scores first)
                connection.zSetCommands().zRemRange(feed, 0, -(maxSize + 1L));
            }
            return null;
        });
    }
}
