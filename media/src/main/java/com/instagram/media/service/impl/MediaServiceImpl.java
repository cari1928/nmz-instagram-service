package com.instagram.media.service.impl;

import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.media.dao.entity.Media;
import com.instagram.media.dao.entity.MediaStatus;
import com.instagram.media.dao.repository.MediaRepository;
import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadRequest;
import com.instagram.media.dto.CreateUploadResponse;
import com.instagram.media.dto.MediaInfo;
import com.instagram.media.service.MediaService;
import com.instagram.media.service.helpers.ImageRenditionService;
import com.instagram.media.service.helpers.PresignedUpload;
import com.instagram.media.service.helpers.StorageClient;

@Service
public class MediaServiceImpl implements MediaService {

    static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;
    static final Duration UPLOAD_URL_TTL = Duration.ofMinutes(15);
    private static final Map<String, String> EXTENSIONS = Map.of("image/jpeg", "jpg", "image/png", "png");
    private static final Set<String> ALLOWED_TYPES = EXTENSIONS.keySet();

    private final MediaRepository repository;
    private final StorageClient storage;
    private final ImageRenditionService renditions;

    public MediaServiceImpl(MediaRepository repository, StorageClient storage, ImageRenditionService renditions) {
        this.repository = repository;
        this.storage = storage;
        this.renditions = renditions;
    }

    @Override
    public CreateUploadResponse createUpload(UUID ownerId, CreateUploadRequest request) {
        if (request.contentType() == null || !ALLOWED_TYPES.contains(request.contentType())) {
            throw new BadRequestException("contentType must be image/jpeg or image/png");
        }
        if (request.sizeBytes() == null || request.sizeBytes() < 1 || request.sizeBytes() > MAX_SIZE_BYTES) {
            throw new BadRequestException("sizeBytes must be between 1 and " + MAX_SIZE_BYTES);
        }
        UUID id = UUID.randomUUID();
        String key = "originals/" + id + "." + EXTENSIONS.get(request.contentType());
        repository.save(new Media(id, ownerId, key, request.contentType(), request.sizeBytes()));
        PresignedUpload upload = storage.presignPut(key, request.contentType(), request.sizeBytes(), UPLOAD_URL_TTL);
        return new CreateUploadResponse(id, upload.url(), upload.expiresAt());
    }

    @Override
    public CompleteUploadResponse complete(UUID ownerId, UUID uploadId) {
        Media media = repository.findByIdAndOwnerId(uploadId, ownerId)
                .orElseThrow(() -> new NotFoundException("Upload not found"));
        if (media.getStatus() == MediaStatus.READY) {
            return new CompleteUploadResponse(media.getId(), media.getStatus());
        }
        long actualSize = storage.sizeOf(media.getS3Key())
                .orElseThrow(() -> new BadRequestException("Uploaded object not found"));
        if (actualSize != media.getSizeBytes()) {
            throw new BadRequestException("Uploaded object size does not match sizeBytes");
        }
        media.markProcessing();
        repository.save(media);

        byte[] rendition = renderOrFail(media);
        String renditionKey = "renditions/" + media.getId() + "_1080.jpg";
        storage.put(renditionKey, rendition, "image/jpeg");
        media.markReady(Map.of("1080", renditionKey));
        repository.save(media);
        return new CompleteUploadResponse(media.getId(), media.getStatus());
    }

    @Override
    public Optional<MediaInfo> find(UUID mediaId) {
        return repository.findById(mediaId)
                .map(m -> new MediaInfo(m.getId(), m.getOwnerId(), m.getStatus(), m.getRenditions()));
    }

    @Override
    public Map<UUID, MediaInfo> findAll(Collection<UUID> mediaIds) {
        return repository.findAllById(mediaIds).stream()
                .map(m -> new MediaInfo(m.getId(), m.getOwnerId(), m.getStatus(), m.getRenditions()))
                .collect(Collectors.toMap(MediaInfo::id, m -> m));
    }

    private byte[] renderOrFail(Media media) {
        try {
            return renditions.render(storage.get(media.getS3Key()));
        } catch (BadRequestException e) {
            media.markFailed();
            repository.save(media);
            throw e;
        }
    }
}
