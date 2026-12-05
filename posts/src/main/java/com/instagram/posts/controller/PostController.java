package com.instagram.posts.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.posts.dto.CreatePostRequest;
import com.instagram.posts.dto.CreatePostResponse;
import com.instagram.posts.dto.CreatePostResult;
import com.instagram.posts.dto.PostListResponse;
import com.instagram.posts.dto.PostResponse;
import com.instagram.posts.service.PostService;

import jakarta.validation.Valid;

@RestController
public class PostController {

    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    /**
     * Creates a post from a {@code READY} media item.
     *
     * @param caller the authenticated user
     * @param idempotencyKey the required {@code Idempotency-Key} header (a UUID)
     * @param request media id and optional caption
     * @return 201 with the new post, or 200 with the original one when the key was already used
     */
    @PostMapping("/v1/posts")
    public ResponseEntity<CreatePostResponse> create(@AuthenticationPrincipal AuthenticatedUser caller,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePostRequest request) {
        CreatePostResult result = postService.create(caller.userId(), idempotencyKey, request);
        return ResponseEntity.status(result.replay() ? HttpStatus.OK : HttpStatus.CREATED).body(result.body());
    }

    /**
     * Reads a post.
     *
     * @param caller the authenticated user
     * @param postId the post id
     * @return 200 with the post, its author and media URLs
     */
    @GetMapping("/v1/posts/{postId}")
    public ResponseEntity<PostResponse> get(@AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID postId) {
        return ResponseEntity.ok(postService.get(caller.userId(), postId));
    }

    /**
     * Lists a user's published posts, newest first.
     *
     * @param userId the author whose posts are listed
     * @param cursor opaque cursor of the previous page, optional
     * @param limit page size, default 20, capped at 50
     * @return 200 with the page and the next cursor
     */
    @GetMapping("/v1/users/{userId}/posts")
    public ResponseEntity<PostListResponse> listByAuthor(@PathVariable UUID userId,
            @RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
        return ResponseEntity.ok(postService.listByAuthor(userId, cursor, limit));
    }
}
