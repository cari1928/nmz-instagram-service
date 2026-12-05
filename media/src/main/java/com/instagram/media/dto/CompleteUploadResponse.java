package com.instagram.media.dto;

import java.util.UUID;

import com.instagram.media.dao.entity.MediaStatus;

/**
 * Result of completing an upload.
 *
 * @param mediaId id of the media row (same as the upload id)
 * @param status {@code READY} in the small version
 */
public record CompleteUploadResponse(UUID mediaId, MediaStatus status) {
}
