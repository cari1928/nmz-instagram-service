package com.instagram.users.controller;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.users.dto.UpdateProfileRequest;
import com.instagram.users.dto.UserMeResponse;
import com.instagram.users.dto.UserProfileResponse;
import com.instagram.users.service.UserService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /**
     * Returns the caller's own profile.
     *
     * @param caller the authenticated user
     * @return the private profile
     */
    @GetMapping("/me")
    public UserMeResponse me(@AuthenticationPrincipal AuthenticatedUser caller) {
        return userService.getMe(caller.userId());
    }

    /**
     * Updates the caller's full name and/or bio.
     *
     * @param caller the authenticated user
     * @param request the fields to change
     * @return the updated private profile
     */
    @PatchMapping("/me")
    public UserMeResponse updateMe(@AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateMe(caller.userId(), request);
    }

    /**
     * Returns another user's public profile.
     *
     * @param caller the authenticated user
     * @param userId id of the profile to read
     * @return the public profile with {@code isFollowedByMe}
     */
    @GetMapping("/{userId}")
    public UserProfileResponse profile(@AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID userId) {
        return userService.getProfile(caller.userId(), userId);
    }
}
