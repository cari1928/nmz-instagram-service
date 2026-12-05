package com.instagram.posts.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * A post as read by the list query, before hydration.
 *
 * @param id post id
 * @param mediaId id of the attached media
 * @param caption the caption, may be null
 * @param createdAt creation time
 */
public record PostRow(UUID id, UUID mediaId, String caption, Instant createdAt) {
}
