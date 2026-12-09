package com.instagram.posts.service;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.instagram.posts.dto.CachedPost;
import com.instagram.posts.dto.CreatePostRequest;
import com.instagram.posts.dto.CreatePostResult;
import com.instagram.posts.dto.PostListResponse;
import com.instagram.posts.dto.PostResponse;
import com.instagram.posts.dto.UpdatePostRequest;

/** Creating and reading posts. */
public interface PostService {

    /**
     * Creates a post from a {@code READY} media item and its outbox event in one transaction.
     * Repeating the same idempotency key returns the original post as a replay.
     *
     * @param callerId the author
     * @param idempotencyKey the raw {@code Idempotency-Key} header, must be a UUID
     * @param request media id and optional caption
     * @return the post and whether it was a replay
     */
    CreatePostResult create(UUID callerId, String idempotencyKey, CreatePostRequest request);

    /**
     * Reads a post through the cache. Non-{@code PUBLISHED} posts are visible only to their author.
     *
     * @param viewerId the caller
     * @param postId the post id
     * @return the post with author and media URLs
     */
    PostResponse get(UUID viewerId, UUID postId);

    /**
     * Lists a user's {@code PUBLISHED} posts, newest first, with keyset pagination straight from Postgres.
     * {@code limit} defaults to 20 and is capped at 50.
     *
     * @param userId the author whose posts are listed
     * @param cursor opaque cursor of the previous page, or null for the first page
     * @param limit page size, or null for the default
     * @return the page and the cursor of the next one
     */
    PostListResponse listByAuthor(UUID userId, String cursor, Integer limit);

    /**
     * Reads many posts for hydration: cache-aside through {@code post:{id}}, one query for the misses. Posts of any
     * status are returned; callers decide what to show.
     *
     * @param postIds the post ids
     * @return the posts found, keyed by id; unknown ids are absent
     */
    Map<UUID, CachedPost> findByIds(Collection<UUID> postIds);

    /**
     * Changes a post's caption. Only the author may edit, and only a non-{@code DELETED} post. The post cache entry is
     * evicted after the update.
     *
     * @param callerId the caller
     * @param postId the post id
     * @param request the new caption; null or a null caption is a 400, over 2200 characters is a 400
     * @throws com.instagram.common.exception.BadRequestException caption null or too long
     * @throws com.instagram.common.exception.NotFoundException unknown or {@code DELETED} post, or someone else's
     *         non-{@code PUBLISHED} post
     * @throws com.instagram.common.exception.ForbiddenException someone else's {@code PUBLISHED} post
     */
    void updateCaption(UUID callerId, UUID postId, UpdatePostRequest request);
}
