package com.instagram.users.service;

import java.util.UUID;

import com.instagram.users.dto.UpdateProfileRequest;
import com.instagram.users.dto.UserMeResponse;
import com.instagram.users.dto.UserProfileResponse;

/** Profile reads and updates. */
public interface UserService {

    /**
     * Reads the caller's own profile straight from the database (always fresh).
     *
     * @param callerId id of the authenticated user
     * @return the private profile, email included
     */
    UserMeResponse getMe(UUID callerId);

    /**
     * Reads a public profile through the Redis cache.
     *
     * @param viewerId id of the authenticated user
     * @param userId id of the profile to read
     * @return the public profile with {@code isFollowedByMe}
     */
    UserProfileResponse getProfile(UUID viewerId, UUID userId);

    /**
     * Updates the caller's full name and/or bio, then evicts the cached profile.
     *
     * @param callerId id of the authenticated user
     * @param request the fields to change; null fields are left unchanged
     * @return the updated private profile
     */
    UserMeResponse updateMe(UUID callerId, UpdateProfileRequest request);
}
