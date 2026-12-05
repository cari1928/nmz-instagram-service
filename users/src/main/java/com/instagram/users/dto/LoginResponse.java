package com.instagram.users.dto;

/**
 * Response of a successful login.
 *
 * @param accessToken the signed JWT
 * @param expiresIn token lifetime in seconds
 */
public record LoginResponse(String accessToken, long expiresIn) {
}
