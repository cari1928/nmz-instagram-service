package com.instagram.feed.service;

import java.util.UUID;

import com.instagram.feed.dto.FeedResponse;

/** Reads a user's feed. */
public interface FeedService {

    /**
     * Reads one page of the caller's feed from Redis, drops posts of unfollowed authors and posts that are not
     * published, and hydrates the rest. {@code limit} defaults to 20 and is capped at 50.
     *
     * @param callerId the feed owner
     * @param cursor opaque cursor of the previous page, or null for the first page
     * @param limit page size, or null for the default
     * @return the page; it may be shorter than the limit and still have a cursor
     */
    FeedResponse getFeed(UUID callerId, String cursor, Integer limit);
}
