package com.instagram.feed.service.helpers;

/**
 * One member of a feed sorted set.
 *
 * @param postId the member, a post id as text
 * @param score the score, the post's creation time in epoch milliseconds
 */
public record FeedEntry(String postId, long score) {
}
