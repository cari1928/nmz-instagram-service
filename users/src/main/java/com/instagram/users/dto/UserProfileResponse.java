package com.instagram.users.dto;

import java.util.UUID;

/**
 * Response of {@code GET /v1/users/{userId}}: the public profile plus the per-viewer follow flag. No email.
 *
 * @param id user id
 * @param username username
 * @param fullName display name, may be null
 * @param bio short bio, may be null
 * @param avatarUrl always null in the small version
 * @param followerCount follower counter
 * @param followingCount following counter
 * @param isFollowedByMe whether the caller follows this user
 */
public record UserProfileResponse(UUID id, String username, String fullName, String bio, String avatarUrl,
        int followerCount, int followingCount, boolean isFollowedByMe) {
}
