package com.instagram.media.service;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadRequest;
import com.instagram.media.dto.CreateUploadResponse;
import com.instagram.media.dto.MediaInfo;

/** Two-step image upload: request a pre-signed URL, then complete to generate the rendition. */
public interface MediaService {

    /**
     * Validates the request, stores an {@code UPLOADING} row and pre-signs the S3 PUT.
     *
     * @param ownerId the caller
     * @param request content type and size of the file to upload
     * @return the upload id, the pre-signed URL and its expiry
     */
    CreateUploadResponse createUpload(UUID ownerId, CreateUploadRequest request);

    /**
     * Checks the uploaded object, generates the 1080 rendition and marks the media {@code READY}.
     * Idempotent: an already {@code READY} upload is returned as is.
     *
     * @param ownerId the caller, must own the upload
     * @param uploadId id of the media row
     * @return the media id and its status
     */
    CompleteUploadResponse complete(UUID ownerId, UUID uploadId);

    /**
     * Looks up a media item by id, whoever owns it. Callers must check the owner themselves.
     *
     * @param mediaId the media id
     * @return the media owner, status and rendition keys, or empty if it does not exist
     */
    Optional<MediaInfo> find(UUID mediaId);

    /**
     * Batch version of {@link #find}: one query for many media items.
     *
     * @param mediaIds the media ids
     * @return the items found, keyed by id; unknown ids are absent
     */
    Map<UUID, MediaInfo> findAll(Collection<UUID> mediaIds);
}
