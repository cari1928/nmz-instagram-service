package com.instagram.posts.dao.repository;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Write side of post likes, in plain SQL so every statement is atomic. Callers run these inside one transaction
 * (see {@code PostLikeServiceImpl}) and touch the counter only when a statement reports a changed row.
 */
@Repository
public class PostLikeWriteRepository {

    private final JdbcClient jdbc;

    public PostLikeWriteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Creates the like, or revives a soft-deleted one. An active like is left untouched.
     *
     * @param postId the post
     * @param userId the user who likes
     * @return 1 if a row was inserted or revived, 0 if the like was already active
     */
    public int activate(UUID postId, UUID userId) {
        return jdbc.sql("INSERT INTO post_likes (post_id, user_id) VALUES (:post, :user) "
                + "ON CONFLICT (post_id, user_id) DO UPDATE SET deleted_at = NULL, created_at = now() "
                + "WHERE post_likes.deleted_at IS NOT NULL")
                .param("post", postId)
                .param("user", userId)
                .update();
    }

    /**
     * Soft-deletes an active like.
     *
     * @param postId the post
     * @param userId the user who unlikes
     * @return 1 if an active like was deleted, 0 if there was none
     */
    public int deactivate(UUID postId, UUID userId) {
        return jdbc.sql("UPDATE post_likes SET deleted_at = now() "
                + "WHERE post_id = :post AND user_id = :user AND deleted_at IS NULL")
                .param("post", postId)
                .param("user", userId)
                .update();
    }

    /**
     * Atomically adds one to a post's like counter.
     *
     * @param postId the post that gained a like
     */
    public void incrementLikeCount(UUID postId) {
        jdbc.sql("UPDATE posts SET like_count = like_count + 1 WHERE id = :id")
                .param("id", postId)
                .update();
    }

    /**
     * Atomically subtracts one from a post's like counter, never going below 0.
     *
     * @param postId the post that lost a like
     */
    public void decrementLikeCount(UUID postId) {
        jdbc.sql("UPDATE posts SET like_count = GREATEST(like_count - 1, 0) WHERE id = :id")
                .param("id", postId)
                .update();
    }
}
