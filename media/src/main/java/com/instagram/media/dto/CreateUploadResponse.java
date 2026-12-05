package com.instagram.media.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Result of requesting an upload.
 *
 * @param uploadId id of the media row
 * @param uploadUrl pre-signed S3 PUT URL
 * @param expiresAt when the URL stops working
 */
public record CreateUploadResponse(UUID uploadId, String uploadUrl, Instant expiresAt) {
}
