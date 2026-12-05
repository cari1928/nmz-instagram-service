package com.instagram.users.dao.repository;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Write side of the follow graph, in plain SQL so every statement is atomic. Callers run these inside one
 * transaction (see {@code FollowServiceImpl}).
 */
@Repository
public class FollowWriteRepository {

    private final JdbcClient jdbc;

    public FollowWriteRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the follow edge unless it already exists.
     *
     * @param followerId the user who follows
     * @param followeeId the user being followed
     * @return 1 if a row was inserted, 0 if the edge already existed
     */
    public int insertIfAbsent(UUID followerId, UUID followeeId) {
        return jdbc.sql("INSERT INTO follows (follower_id, followee_id) VALUES (:follower, :followee) "
                + "ON CONFLICT DO NOTHING")
                .param("follower", followerId)
                .param("followee", followeeId)
                .update();
    }

    /**
     * Atomically adds one to a user's follower counter ({@code SET x = x + 1}, no read-modify-write).
     *
     * @param userId the user who gained a follower
     */
    public void incrementFollowerCount(UUID userId) {
        jdbc.sql("UPDATE users SET follower_count = follower_count + 1 WHERE id = :id")
                .param("id", userId)
                .update();
    }

    /**
     * Atomically adds one to a user's following counter.
     *
     * @param userId the user who started following someone
     */
    public void incrementFollowingCount(UUID userId) {
        jdbc.sql("UPDATE users SET following_count = following_count + 1 WHERE id = :id")
                .param("id", userId)
                .update();
    }

    /**
     * Deletes the follow edge if it exists.
     *
     * @param followerId the user who follows
     * @param followeeId the user being followed
     * @return 1 if a row was deleted, 0 if there was no such edge
     */
    public int deleteIfPresent(UUID followerId, UUID followeeId) {
        return jdbc.sql("DELETE FROM follows WHERE follower_id = :follower AND followee_id = :followee")
                .param("follower", followerId)
                .param("followee", followeeId)
                .update();
    }

    /**
     * Atomically subtracts one from a user's follower counter, never going below 0.
     *
     * @param userId the user who lost a follower
     */
    public void decrementFollowerCount(UUID userId) {
        jdbc.sql("UPDATE users SET follower_count = GREATEST(follower_count - 1, 0) WHERE id = :id")
                .param("id", userId)
                .update();
    }

    /**
     * Atomically subtracts one from a user's following counter, never going below 0.
     *
     * @param userId the user who stopped following someone
     */
    public void decrementFollowingCount(UUID userId) {
        jdbc.sql("UPDATE users SET following_count = GREATEST(following_count - 1, 0) WHERE id = :id")
                .param("id", userId)
                .update();
    }
}
