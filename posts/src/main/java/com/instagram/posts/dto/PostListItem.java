package com.instagram.posts.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.instagram.users.dto.AuthorSummary;

/**
 * One post of a list; same shape as the feed items, without {@code status} since every item is published.
 *
 * @param postId id of the post
 * @param author the author card
 * @param media width to public URL; empty if the media has no rendition
 * @param caption the caption, may be null
 * @param createdAt creation time
 */
public record PostListItem(UUID postId, AuthorSummary author, Map<String, String> media, String caption,
        Instant createdAt) {
}
