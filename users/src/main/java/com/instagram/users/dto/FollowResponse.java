package com.instagram.users.dto;

/**
 * Response of the follow endpoints.
 *
 * @param following whether the caller follows the user after the call
 */
public record FollowResponse(boolean following) {
}
