package com.instagram.posts.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.instagram.posts.dao.entity.PostStatus;
import com.instagram.users.dto.AuthorSummary;

/**
 * Body of {@code GET /v1/posts/{postId}}.
 *
 * @param postId id of the post
 * @param author the author card
 * @param media width to public URL; a single {@code 1080} entry in the small version
 * @param caption the caption, may be null
 * @param status post status
 * @param createdAt creation time
 */
public record PostResponse(UUID postId, AuthorSummary author, Map<String, String> media, String caption,
        PostStatus status, Instant createdAt) {
}
