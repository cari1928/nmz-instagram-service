package com.instagram.media.dto;

import java.util.Map;
import java.util.UUID;

import com.instagram.media.dao.entity.MediaStatus;

/**
 * Read-only view of a media item for other modules.
 *
 * @param id media id
 * @param ownerId id of the user who uploaded it
 * @param status current status
 * @param renditions width to S3 key, null until {@code READY}
 */
public record MediaInfo(UUID id, UUID ownerId, MediaStatus status, Map<String, String> renditions) {
}
