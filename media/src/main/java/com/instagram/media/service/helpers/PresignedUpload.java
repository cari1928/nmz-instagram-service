package com.instagram.media.service.helpers;

import java.time.Instant;

/**
 * A pre-signed S3 PUT.
 *
 * @param url the signed URL
 * @param expiresAt when it stops working
 */
public record PresignedUpload(String url, Instant expiresAt) {
}
