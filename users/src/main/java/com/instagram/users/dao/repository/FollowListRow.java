package com.instagram.users.dao.repository;

import java.util.UUID;

/**
 * One row of a follow list query.
 *
 * @param userId the listed user
 * @param username the listed user's username
 * @param followedAtMs the follow's {@code created_at}, truncated to epoch milliseconds (the cursor precision)
 */
public record FollowListRow(UUID userId, String username, long followedAtMs) {
}
