package com.instagram.fanout.service;

import com.instagram.fanout.dto.PostPublishedEvent;

/** Fan-out on write: puts a published post into its author's feed and into every follower's feed. */
public interface FanoutService {

    /**
     * Writes the post to the author's own feed, then to the feeds of all followers, page by page. Safe to repeat for
     * the same event.
     *
     * @param event the published post
     */
    void fanOut(PostPublishedEvent event);
}
