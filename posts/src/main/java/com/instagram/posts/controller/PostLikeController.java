package com.instagram.posts.controller;

import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.posts.dto.LikeResponse;
import com.instagram.posts.service.PostLikeService;

@RestController
public class PostLikeController {

    private final PostLikeService postLikeService;

    public PostLikeController(PostLikeService postLikeService) {
        this.postLikeService = postLikeService;
    }

    /**
     * Makes the caller like a post. Idempotent; any request body is ignored.
     *
     * @param caller the authenticated user
     * @param postId the post to like
     * @return 200 with {@code liked = true}
     */
    @PostMapping("/v1/posts/{postId}/like")
    public LikeResponse like(@AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID postId) {
        return postLikeService.like(caller.userId(), postId);
    }

    /**
     * Removes the caller's like from a post. Idempotent.
     *
     * @param caller the authenticated user
     * @param postId the post to unlike
     * @return 200 with {@code liked = false}
     */
    @DeleteMapping("/v1/posts/{postId}/like")
    public LikeResponse unlike(@AuthenticationPrincipal AuthenticatedUser caller, @PathVariable UUID postId) {
        return postLikeService.unlike(caller.userId(), postId);
    }
}
