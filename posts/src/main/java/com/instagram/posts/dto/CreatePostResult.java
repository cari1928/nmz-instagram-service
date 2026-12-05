package com.instagram.posts.dto;

/**
 * Outcome of {@code create}, so the controller can pick 201 or 200.
 *
 * @param body the response body
 * @param replay true when the idempotency key was already used and the original post is returned
 */
public record CreatePostResult(CreatePostResponse body, boolean replay) {
}
