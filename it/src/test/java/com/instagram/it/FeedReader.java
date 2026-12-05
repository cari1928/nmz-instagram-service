package com.instagram.it;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Reads the {@code feed:{userId}} sorted sets the fan-out writes. */
public class FeedReader {

    private final StringRedisTemplate redis;

    public FeedReader(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * One feed entry.
     *
     * @param postId the member, a plain post id
     * @param score the score, the post's creation time in epoch milliseconds
     */
    public record Entry(String postId, long score) {
    }

    /**
     * Reads a feed, newest first.
     *
     * @param userId the feed owner
     * @return the entries, empty if the feed does not exist
     */
    public List<Entry> feed(UUID userId) {
        var entries = redis.opsForZSet().reverseRangeWithScores("feed:" + userId, 0, -1);
        if (entries == null) {
            return List.of();
        }
        return entries.stream().map(e -> new Entry(e.getValue(), e.getScore().longValue())).toList();
    }

    /**
     * Reads only the post ids of a feed, newest first.
     *
     * @param userId the feed owner
     * @return the post ids
     */
    public List<String> postIds(UUID userId) {
        return feed(userId).stream().map(Entry::postId).toList();
    }

    /**
     * Lists every {@code feed:*} key with {@code SCAN}.
     *
     * @return the keys
     */
    public Set<String> feedKeys() {
        return redis.execute((RedisCallback<Set<String>>) connection -> {
            Set<String> keys = new HashSet<>();
            try (Cursor<byte[]> cursor = connection.keyCommands()
                    .scan(ScanOptions.scanOptions().match("feed:*").count(1000).build())) {
                while (cursor.hasNext()) {
                    keys.add(new String(cursor.next(), StandardCharsets.UTF_8));
                }
            }
            return keys;
        });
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
}
