package com.instagram.media.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.instagram.common.security.AuthenticatedUser;
import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadRequest;
import com.instagram.media.dto.CreateUploadResponse;
import com.instagram.media.service.MediaService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/v1/media/uploads")
public class MediaController {

    private final MediaService mediaService;

    public MediaController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    /**
     * Requests a pre-signed URL to upload an image straight to S3.
     *
     * @param caller the authenticated user
     * @param request content type and size of the file
     * @return 201 with the upload id, URL and expiry
     */
    @PostMapping
    public ResponseEntity<CreateUploadResponse> createUpload(@AuthenticationPrincipal AuthenticatedUser caller,
            @Valid @RequestBody CreateUploadRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(mediaService.createUpload(caller.userId(), request));
    }

    /**
     * Completes an upload: generates the rendition and marks the media {@code READY}.
     *
     * @param caller the authenticated user
     * @param uploadId id returned by {@link #createUpload}
     * @return 200 with the media id and status
     */
    @PostMapping("/{uploadId}/complete")
    public ResponseEntity<CompleteUploadResponse> complete(@AuthenticationPrincipal AuthenticatedUser caller,
            @PathVariable UUID uploadId) {
        return ResponseEntity.ok(mediaService.complete(caller.userId(), uploadId));
    }
}
