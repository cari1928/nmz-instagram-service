package com.instagram.users.dto;

import java.util.UUID;

/**
 * Response of {@code GET} and {@code PATCH /v1/users/me}: the caller's own profile, including the email.
 *
 * @param id user id
 * @param username username
 * @param email email, never cached
 * @param fullName display name, may be null
 * @param bio short bio, may be null
 * @param avatarUrl always null in the small version
 * @param followerCount follower counter
 * @param followingCount following counter
 */
public record UserMeResponse(UUID id, String username, String email, String fullName, String bio, String avatarUrl,
        int followerCount, int followingCount) {
}
