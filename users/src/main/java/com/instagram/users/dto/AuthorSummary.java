package com.instagram.users.dto;

import java.util.UUID;

/**
 * The short author card shown on posts.
 *
 * @param id user id
 * @param username username
 * @param avatarUrl always null in the small version
 */
public record AuthorSummary(UUID id, String username, String avatarUrl) {
}
