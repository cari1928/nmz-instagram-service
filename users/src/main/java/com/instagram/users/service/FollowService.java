package com.instagram.users.service;

import java.util.UUID;

import com.instagram.users.dto.FollowListResponse;
import com.instagram.users.dto.FollowResponse;

/** Follow graph writes. */
public interface FollowService {

    /**
     * Makes the caller follow another user. Idempotent: following twice leaves the counters untouched.
     *
     * @param followerId id of the authenticated caller
     * @param followeeId id of the user to follow
     * @return {@code following = true}
     */
    FollowResponse follow(UUID followerId, UUID followeeId);

    /**
     * Makes the caller stop following another user. Idempotent: unfollowing someone not followed changes nothing.
     *
     * @param followerId id of the authenticated caller
     * @param followeeId id of the user to unfollow
     * @return {@code following = false}
     */
    FollowResponse unfollow(UUID followerId, UUID followeeId);

    /**
     * Lists a user's followers, newest follow first, with keyset pagination.
     *
     * @param userId the user whose followers are listed
     * @param cursor opaque cursor from the previous page, or null
     * @param limit page size (default 20, capped at 50), or null
     * @return one page of followers
     */
    FollowListResponse listFollowers(UUID userId, String cursor, Integer limit);

    /**
     * Lists the users a user follows, newest follow first, with keyset pagination.
     *
     * @param userId the user whose following list is read
     * @param cursor opaque cursor from the previous page, or null
     * @param limit page size (default 20, capped at 50), or null
     * @return one page of followed users
     */
    FollowListResponse listFollowing(UUID userId, String cursor, Integer limit);
}
