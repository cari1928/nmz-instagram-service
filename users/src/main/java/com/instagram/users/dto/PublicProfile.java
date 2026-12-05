package com.instagram.users.dto;

import java.util.UUID;

/**
 * The viewer-independent part of a profile: what is cached in Redis and shown to every caller.
 *
 * @param id user id
 * @param username username
 * @param fullName display name, may be null
 * @param bio short bio, may be null
 * @param avatarUrl always null in the small version
 * @param followerCount denormalized follower counter
 * @param followingCount denormalized following counter
 */
public record PublicProfile(UUID id, String username, String fullName, String bio, String avatarUrl,
        int followerCount, int followingCount) {
}
