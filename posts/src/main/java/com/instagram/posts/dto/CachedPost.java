package com.instagram.posts.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.instagram.posts.dao.entity.PostStatus;

/**
 * What {@code post:{postId}} holds in Redis: rendition keys rather than URLs, so a change of the public base URL
 * needs no flush. Also meant for the feed hydration.
 *
 * @param authorId author id
 * @param caption caption, may be null
 * @param status post status
 * @param createdAt creation time
 * @param renditions width to S3 key
 */
public record CachedPost(UUID authorId, String caption, PostStatus status, Instant createdAt,
        Map<String, String> renditions) {
}
