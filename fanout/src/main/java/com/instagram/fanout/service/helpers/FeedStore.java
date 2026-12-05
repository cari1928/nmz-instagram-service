package com.instagram.fanout.service.helpers;

import java.util.Collection;
import java.util.UUID;

/** Writes posts into users' feeds; an interface so the fan-out can be tested without Redis. */
public interface FeedStore {

    /**
     * Adds a post to each feed and trims every feed to its newest entries. Adding the same post with the same
     * score again changes nothing.
     *
     * @param userIds owners of the feeds to write
     * @param postId the post to add
     * @param score the sort score, the post's creation time in epoch milliseconds
     * @param maxSize number of newest entries to keep per feed
     */
    void addAndTrim(Collection<UUID> userIds, UUID postId, long score, int maxSize);
}
