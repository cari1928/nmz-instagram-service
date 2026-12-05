package com.instagram.users.controller;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.users.dto.FollowListResponse;
import com.instagram.users.dto.FollowResponse;
import com.instagram.users.service.FollowService;

@RestController
@RequestMapping("/v1/users/{userId}")
public class FollowController {

    private final FollowService followService;

    public FollowController(FollowService followService) {
        this.followService = followService;
    }

    /**
     * Makes the caller follow {@code userId}. The request body ({@code {}}) is ignored.
     *
     * @param caller the authenticated user
     * @param userId id of the user to follow
     * @return 200 with {@code following = true}
     */
    @PostMapping("/follow")
    public FollowResponse follow(@AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID userId) {
        return followService.follow(caller.userId(), userId);
    }

    /**
     * Makes the caller stop following {@code userId}.
     *
     * @param caller the authenticated user
     * @param userId id of the user to unfollow
     * @return 200 with {@code following = false}
     */
    @DeleteMapping("/follow")
    public FollowResponse unfollow(@AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID userId) {
        return followService.unfollow(caller.userId(), userId);
    }

    /**
     * Lists a user's followers, newest follow first.
     *
     * @param userId the user whose followers are listed
     * @param cursor opaque cursor from the previous page
     * @param limit page size (default 20, max 50)
     * @return one page of followers
     */
    @GetMapping("/followers")
    public FollowListResponse followers(@PathVariable UUID userId, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return followService.listFollowers(userId, cursor, limit);
    }

    /**
     * Lists the users a user follows, newest follow first.
     *
     * @param userId the user whose following list is read
     * @param cursor opaque cursor from the previous page
     * @param limit page size (default 20, max 50)
     * @return one page of followed users
     */
    @GetMapping("/following")
    public FollowListResponse following(@PathVariable UUID userId, @RequestParam(required = false) String cursor,
            @RequestParam(required = false) Integer limit) {
        return followService.listFollowing(userId, cursor, limit);
    }
}
