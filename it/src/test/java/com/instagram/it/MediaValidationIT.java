package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.instagram.media.dto.CreateUploadResponse;

/** Error cases of create and complete. */
class MediaValidationIT extends AbstractMediaIT {

    private static final long MAX = 10_485_760L;

    @Test
    void unsupportedContentTypeIsRejectedAndNoRowIsCreated() {
        flowAs(SeedUsers.ANN).createRaw("{\"contentType\":\"image/gif\",\"sizeBytes\":1000}")
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);

        assertThat(mediaRows()).isZero();
    }

    @Test
    void sizeLimitsAreEnforced() {
        MediaFlow flow = flowAs(SeedUsers.ANN);

        flow.createRaw("{\"contentType\":\"image/jpeg\",\"sizeBytes\":0}").expectStatus().isBadRequest();
        flow.createRaw("{\"contentType\":\"image/jpeg\",\"sizeBytes\":" + (MAX + 1) + "}").expectStatus().isBadRequest();
        assertThat(mediaRows()).isZero();

        flow.createRaw("{\"contentType\":\"image/jpeg\",\"sizeBytes\":" + MAX + "}").expectStatus().isCreated();
        assertThat(mediaRows()).isEqualTo(1);
    }

    @Test
    void missingFieldsReturnAnErrorsList() {
        flowAs(SeedUsers.ANN).createRaw("{}").expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON)
                .expectBody().jsonPath("$.errors").isNotEmpty();
    }

    @Test
    void completeWithoutAnUploadedObjectIsRejectedAndStaysUploading() {
        MediaFlow flow = flowAs(SeedUsers.ANN);
        CreateUploadResponse upload = flow.create("image/jpeg", 1000);

        flow.complete(upload.uploadId().toString()).expectStatus().isBadRequest();

        assertThat(statusOf(upload.uploadId())).isEqualTo("UPLOADING");
    }

    @Test
    void uploadingADifferentNumberOfBytesThanDeclaredNeverReachesReady() {
        MediaFlow flow = flowAs(SeedUsers.ANN);
        byte[] jpeg = ImageFixtures.jpeg(300, 200);
        CreateUploadResponse upload = flow.create("image/jpeg", jpeg.length + 100L);

        int putStatus = flow.put(upload.uploadUrl(), "image/jpeg", jpeg);

        if (putStatus >= 400) {
            // S3 enforced the signed Content-Length: nothing was stored, so complete finds no object
            assertThat(objectExists("originals/" + upload.uploadId() + ".jpg")).isFalse();
        }
        // Otherwise (LocalStack may not enforce it) the size check in complete rejects it
        flow.complete(upload.uploadId().toString()).expectStatus().isBadRequest();
        assertThat(statusOf(upload.uploadId())).isEqualTo("UPLOADING");
    }

    @Test
    void nonImageBytesFailTheUpload() {
        MediaFlow flow = flowAs(SeedUsers.ANN);
        byte[] junk = ImageFixtures.notAnImage();
        CreateUploadResponse upload = flow.create("image/jpeg", junk.length);
        flow.put(upload.uploadUrl(), "image/jpeg", junk);

        flow.complete(upload.uploadId().toString()).expectStatus().isBadRequest();

        assertThat(statusOf(upload.uploadId())).isEqualTo("FAILED");
        assertThat(renditionCount()).isZero();
    }

    @Test
    void imagesOver40MegapixelsFailTheUpload() {
        MediaFlow flow = flowAs(SeedUsers.ANN);
        byte[] huge = ImageFixtures.hugePng();
        CreateUploadResponse upload = flow.create("image/png", huge.length);
        flow.put(upload.uploadUrl(), "image/png", huge);

        flow.complete(upload.uploadId().toString()).expectStatus().isBadRequest();

        assertThat(statusOf(upload.uploadId())).isEqualTo("FAILED");
        assertThat(renditionCount()).isZero();
    }

    @Test
    void unknownUploadIsNotFoundAndMalformedIdIsBadRequest() {
        MediaFlow flow = flowAs(SeedUsers.ANN);

        flow.complete(UUID.randomUUID().toString()).expectStatus().isNotFound();
        flow.complete("not-a-uuid").expectStatus().isBadRequest();
    }
}
