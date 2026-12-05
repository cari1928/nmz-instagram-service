package com.instagram.users.service.helpers;

import org.springframework.stereotype.Component;

import com.instagram.users.dao.entity.User;
import com.instagram.users.dto.PublicProfile;
import com.instagram.users.dto.UserMeResponse;
import com.instagram.users.dto.UserProfileResponse;

/** Maps {@link User} to the profile DTOs. Avatars are not in the small version, so {@code avatarUrl} is null. */
@Component
public class UserMapper {

    /**
     * Maps the caller's own profile, email included.
     *
     * @param user the user entity
     * @return the private profile
     */
    public UserMeResponse toMe(User user) {
        return new UserMeResponse(user.getId(), user.getUsername(), user.getEmail(), user.getFullName(),
                user.getBio(), null, user.getFollowerCount(), user.getFollowingCount());
    }

    /**
     * Maps the viewer-independent public profile (no email).
     *
     * @param user the user entity
     * @return the public profile
     */
    public PublicProfile toPublic(User user) {
        return new PublicProfile(user.getId(), user.getUsername(), user.getFullName(), user.getBio(), null,
                user.getFollowerCount(), user.getFollowingCount());
    }

    /**
     * Adds the per-viewer follow flag to a public profile.
     *
     * @param profile the public profile
     * @param followedByViewer whether the viewer follows this user
     * @return the response for {@code GET /v1/users/{userId}}
     */
    public UserProfileResponse toResponse(PublicProfile profile, boolean followedByViewer) {
        return new UserProfileResponse(profile.id(), profile.username(), profile.fullName(), profile.bio(),
                profile.avatarUrl(), profile.followerCount(), profile.followingCount(), followedByViewer);
    }
}
