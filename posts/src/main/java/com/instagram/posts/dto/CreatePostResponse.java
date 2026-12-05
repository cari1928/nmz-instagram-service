package com.instagram.posts.dto;

import java.time.Instant;
import java.util.UUID;

import com.instagram.posts.dao.entity.PostStatus;

/**
 * Result of creating a post.
 *
 * @param postId id of the post
 * @param status {@code PUBLISHED} in the small version
 * @param createdAt creation time
 */
public record CreatePostResponse(UUID postId, PostStatus status, Instant createdAt) {
}
