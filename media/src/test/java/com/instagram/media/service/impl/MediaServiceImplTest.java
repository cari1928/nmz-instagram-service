package com.instagram.media.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.instagram.common.exception.BadRequestException;
import com.instagram.common.exception.NotFoundException;
import com.instagram.media.dao.entity.Media;
import com.instagram.media.dao.entity.MediaStatus;
import com.instagram.media.dao.repository.MediaRepository;
import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadRequest;
import com.instagram.media.dto.CreateUploadResponse;
import com.instagram.media.service.helpers.ImageRenditionService;
import com.instagram.media.service.helpers.PresignedUpload;
import com.instagram.media.service.helpers.StorageClient;

class MediaServiceImplTest {

    private static final long MAX = 10_485_760L;

    private final MediaRepository repository = mock(MediaRepository.class);
    private final StorageClient storage = mock(StorageClient.class);
    private final ImageRenditionService renditions = mock(ImageRenditionService.class);
    private final UUID owner = UUID.randomUUID();
    private MediaServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MediaServiceImpl(repository, storage, renditions);
    }

    @Test
    void createUploadRejectsOtherContentTypes() {
        assertThatThrownBy(() -> service.createUpload(owner, new CreateUploadRequest("image/gif", 100L)))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(repository, storage);
    }

    @Test
    void createUploadRejectsZeroAndOversizedFiles() {
        assertThatThrownBy(() -> service.createUpload(owner, new CreateUploadRequest("image/png", 0L)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.createUpload(owner, new CreateUploadRequest("image/png", MAX + 1)))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(repository, storage);
    }

    @Test
    void createUploadSavesAnUploadingRowAndPresignsFor15Minutes() {
        Instant expires = Instant.parse("2026-12-05T10:15:00Z");
        when(storage.presignPut(anyString(), anyString(), org.mockito.ArgumentMatchers.anyLong(), any()))
                .thenReturn(new PresignedUpload("http://s3/signed", expires));

        CreateUploadResponse response = service.createUpload(owner, new CreateUploadRequest("image/jpeg", MAX));

        ArgumentCaptor<Media> saved = ArgumentCaptor.forClass(Media.class);
        verify(repository).save(saved.capture());
        Media media = saved.getValue();
        assertThat(media.getId()).isEqualTo(response.uploadId());
        assertThat(media.getOwnerId()).isEqualTo(owner);
        assertThat(media.getStatus()).isEqualTo(MediaStatus.UPLOADING);
        assertThat(media.getS3Key()).isEqualTo("originals/" + media.getId() + ".jpg");
        assertThat(media.getContentType()).isEqualTo("image/jpeg");
        assertThat(media.getSizeBytes()).isEqualTo(MAX);
        verify(storage).presignPut(media.getS3Key(), "image/jpeg", MAX, Duration.ofMinutes(15));
        assertThat(response.uploadUrl()).isEqualTo("http://s3/signed");
        assertThat(response.expiresAt()).isEqualTo(expires);
    }

    @Test
    void completeOfAnotherUsersUploadIsNotFound() {
        UUID id = UUID.randomUUID();
        when(repository.findByIdAndOwnerId(id, owner)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.complete(owner, id)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(storage);
    }

    @Test
    void completeOfAReadyUploadReturnsWithoutTouchingS3() {
        Media media = media();
        media.markReady(Map.of("1080", "renditions/x_1080.jpg"));
        when(repository.findByIdAndOwnerId(media.getId(), owner)).thenReturn(Optional.of(media));

        CompleteUploadResponse response = service.complete(owner, media.getId());

        assertThat(response).isEqualTo(new CompleteUploadResponse(media.getId(), MediaStatus.READY));
        verifyNoInteractions(storage, renditions);
    }

    @Test
    void completeFailsWhenTheObjectIsMissing() {
        Media media = media();
        when(repository.findByIdAndOwnerId(media.getId(), owner)).thenReturn(Optional.of(media));
        when(storage.sizeOf(media.getS3Key())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.complete(owner, media.getId())).isInstanceOf(BadRequestException.class);
        assertThat(media.getStatus()).isEqualTo(MediaStatus.UPLOADING);
    }

    @Test
    void completeFailsWhenTheSizeDiffers() {
        Media media = media();
        when(repository.findByIdAndOwnerId(media.getId(), owner)).thenReturn(Optional.of(media));
        when(storage.sizeOf(media.getS3Key())).thenReturn(Optional.of(media.getSizeBytes() + 1));

        assertThatThrownBy(() -> service.complete(owner, media.getId())).isInstanceOf(BadRequestException.class);
        verify(storage, never()).get(anyString());
    }

    @Test
    void completeMarksTheMediaFailedWhenTheImageCannotBeDecoded() {
        Media media = media();
        byte[] bytes = {1, 2, 3};
        when(repository.findByIdAndOwnerId(media.getId(), owner)).thenReturn(Optional.of(media));
        when(storage.sizeOf(media.getS3Key())).thenReturn(Optional.of(media.getSizeBytes()));
        when(storage.get(media.getS3Key())).thenReturn(bytes);
        when(renditions.render(bytes)).thenThrow(new BadRequestException("not an image"));

        assertThatThrownBy(() -> service.complete(owner, media.getId())).isInstanceOf(BadRequestException.class);

        assertThat(media.getStatus()).isEqualTo(MediaStatus.FAILED);
        verify(repository, org.mockito.Mockito.times(2)).save(media);
        verify(storage, never()).put(anyString(), any(), anyString());
    }

    @Test
    void completeStoresTheRenditionAndMarksTheMediaReady() {
        Media media = media();
        byte[] original = {1};
        byte[] rendition = {2};
        when(repository.findByIdAndOwnerId(media.getId(), owner)).thenReturn(Optional.of(media));
        when(storage.sizeOf(media.getS3Key())).thenReturn(Optional.of(media.getSizeBytes()));
        when(storage.get(media.getS3Key())).thenReturn(original);
        when(renditions.render(original)).thenReturn(rendition);

        CompleteUploadResponse response = service.complete(owner, media.getId());

        String key = "renditions/" + media.getId() + "_1080.jpg";
        verify(storage).put(key, rendition, "image/jpeg");
        assertThat(media.getStatus()).isEqualTo(MediaStatus.READY);
        assertThat(media.getRenditions()).isEqualTo(Map.of("1080", key));
        assertThat(response).isEqualTo(new CompleteUploadResponse(media.getId(), MediaStatus.READY));
    }

    @Test
    void findExposesOwnerStatusAndRenditionKeys() {
        Media media = media();
        media.markReady(Map.of("1080", "renditions/x_1080.jpg"));
        when(repository.findById(media.getId())).thenReturn(Optional.of(media));

        var info = service.find(media.getId()).orElseThrow();

        assertThat(info.ownerId()).isEqualTo(owner);
        assertThat(info.status()).isEqualTo(MediaStatus.READY);
        assertThat(info.renditions()).containsEntry("1080", "renditions/x_1080.jpg");
        assertThat(service.find(UUID.randomUUID())).isEmpty();
    }

    @Test
    void findAllReturnsTheKnownItemsKeyedById() {
        Media media = media();
        when(repository.findAllById(java.util.List.of(media.getId()))).thenReturn(java.util.List.of(media));

        assertThat(service.findAll(java.util.List.of(media.getId()))).containsOnlyKeys(media.getId());
    }

    private Media media() {
        UUID id = UUID.randomUUID();
        return new Media(id, owner, "originals/" + id + ".jpg", "image/jpeg", 1234L);
    }
}
