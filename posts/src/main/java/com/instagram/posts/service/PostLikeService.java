package com.instagram.posts.service;

import java.util.UUID;

import com.instagram.posts.dto.LikeResponse;

/** Liking and unliking posts. Both operations are idempotent. */
public interface PostLikeService {

    /**
     * Likes a {@code PUBLISHED} post. Liking again changes nothing.
     *
     * @param callerId the user who likes
     * @param postId the post id
     * @return {@code liked = true}
     */
    LikeResponse like(UUID callerId, UUID postId);

    /**
     * Removes the caller's like. Unliking a post that is not liked changes nothing and still succeeds.
     *
     * @param callerId the user who unlikes
     * @param postId the post id
     * @return {@code liked = false}
     */
    LikeResponse unlike(UUID callerId, UUID postId);
}
