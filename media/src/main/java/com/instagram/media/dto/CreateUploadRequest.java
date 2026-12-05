package com.instagram.media.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /v1/media/uploads}. The allowed values are enforced by the service.
 *
 * @param contentType {@code image/jpeg} or {@code image/png}
 * @param sizeBytes size of the file, 1 to 10 485 760
 */
public record CreateUploadRequest(@NotNull String contentType, @NotNull Long sizeBytes) {
}
