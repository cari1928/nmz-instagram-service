package com.instagram.common.security;

import java.util.UUID;

/**
 * The caller of the current request, read from the JWT. Lives in {@code common} so feature modules
 * can use it without depending on {@code users}.
 *
 * @param userId id of the authenticated user (JWT {@code sub})
 * @param username username of the authenticated user
 */
public record AuthenticatedUser(UUID userId, String username) {
}
