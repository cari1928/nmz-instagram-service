package com.instagram.users.dto;

import java.util.UUID;

/**
 * One entry of a followers or following list.
 *
 * @param id user id
 * @param username username
 * @param avatarUrl always null in the small version
 */
public record FollowUserItem(UUID id, String username, String avatarUrl) {
}
