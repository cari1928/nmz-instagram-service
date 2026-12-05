package com.instagram.feed.service.helpers;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.instagram.common.exception.ServiceUnavailableException;
import com.instagram.common.utilities.FeedKeys;
import com.instagram.common.utilities.PageCursor;

/** Reads and cleans the {@code feed:{userId}} sorted sets written by the fan-out. */
@Component
public class FeedReader {

    private static final Logger LOG = LoggerFactory.getLogger(FeedReader.class);

    private final StringRedisTemplate redis;

    public FeedReader(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Reads entries newest first, starting at the cursor's score (inclusive; the caller skips the ties it already
     * returned) and skipping {@code offset} entries counted from that start.
     *
     * @param userId the feed owner
     * @param after the cursor of the previous page, or null to start at the newest entry
     * @param offset entries to skip from the starting score
     * @param count entries to read
     * @return the entries, empty at the end of the feed or when the feed does not exist
     * @throws ServiceUnavailableException if Redis cannot be reached
     */
    public List<FeedEntry> read(UUID userId, PageCursor after, int offset, int count) {
        double max = after == null ? Double.POSITIVE_INFINITY : after.epochMs();
        try {
            var tuples = redis.opsForZSet().reverseRangeByScoreWithScores(FeedKeys.of(userId),
                    Double.NEGATIVE_INFINITY, max, offset, count);
            if (tuples == null) {
                return List.of();
            }
            return tuples.stream().map(t -> new FeedEntry(t.getValue(), t.getScore().longValue())).toList();
        } catch (RuntimeException e) {
            throw new ServiceUnavailableException("The feed is temporarily unavailable", e);
        }
    }

    /**
     * Removes stale entries (deleted or missing posts). Best effort: failures are logged and ignored.
     *
     * @param userId the feed owner
     * @param postIds the members to remove
     */
    public void remove(UUID userId, Collection<String> postIds) {
        if (postIds.isEmpty()) {
            return;
        }
        try {
            redis.opsForZSet().remove(FeedKeys.of(userId), postIds.toArray());
        } catch (RuntimeException e) {
            LOG.warn("Could not remove {} stale entries from the feed of {}", postIds.size(), userId, e);
        }
    }
}
