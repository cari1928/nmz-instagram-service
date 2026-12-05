package com.instagram.users.dto;

import java.util.UUID;

/**
 * Response of a successful registration.
 *
 * @param userId id of the new user
 * @param username the stored (lowercase) username
 */
public record RegisterResponse(UUID userId, String username) {
}
