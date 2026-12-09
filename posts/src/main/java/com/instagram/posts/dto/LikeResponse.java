package com.instagram.posts.dto;

/**
 * Response of the like endpoints.
 *
 * @param liked whether the caller likes the post after the call
 */
public record LikeResponse(boolean liked) {
}
