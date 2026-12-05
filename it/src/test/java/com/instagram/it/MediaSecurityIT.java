package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadResponse;

/** Authentication and ownership. */
class MediaSecurityIT extends AbstractMediaIT {

    @Test
    void endpointsRequireAToken() {
        client.post().uri("/v1/media/uploads").contentType(MediaType.APPLICATION_JSON)
                .body("{\"contentType\":\"image/jpeg\",\"sizeBytes\":10}").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
        client.post().uri("/v1/media/uploads/{id}/complete", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON).body("{}").exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    void anotherUserCannotCompleteMyUpload() {
        MediaFlow ann = flowAs(SeedUsers.ANN);
        byte[] jpeg = ImageFixtures.jpeg(400, 300);
        CreateUploadResponse upload = ann.create("image/jpeg", jpeg.length);
        ann.put(upload.uploadUrl(), "image/jpeg", jpeg);

        flowAs(SeedUsers.BOB).complete(upload.uploadId().toString()).expectStatus().isNotFound();

        assertThat(statusOf(upload.uploadId())).isEqualTo("UPLOADING");
        assertThat(renditionCount()).isZero();
    }

    @Test
    void completingTwiceReturnsTheSameBodyAndKeepsTheRendition() {
        MediaFlow ann = flowAs(SeedUsers.ANN);
        byte[] jpeg = ImageFixtures.jpeg(1200, 800);
        CreateUploadResponse upload = ann.create("image/jpeg", jpeg.length);
        ann.put(upload.uploadUrl(), "image/jpeg", jpeg);
        String id = upload.uploadId().toString();
        String key = "renditions/" + id + "_1080.jpg";

        CompleteUploadResponse first = ann.complete(id).expectStatus().isOk()
                .expectBody(CompleteUploadResponse.class).returnResult().getResponseBody();
        String etag = s3.headObject(r -> r.bucket(SharedContainers.BUCKET).key(key)).eTag();
        var modified = s3.headObject(r -> r.bucket(SharedContainers.BUCKET).key(key)).lastModified();
        CompleteUploadResponse second = ann.complete(id).expectStatus().isOk()
                .expectBody(CompleteUploadResponse.class).returnResult().getResponseBody();

        assertThat(second).isEqualTo(first);
        var after = s3.headObject(r -> r.bucket(SharedContainers.BUCKET).key(key));
        assertThat(after.eTag()).isEqualTo(etag);
        assertThat(after.lastModified()).isEqualTo(modified);
    }

    @Test
    void concurrentUploadsOfTwoUsersDoNotInterfere() {
        CompletableFuture<MediaFlow.Result> ann = CompletableFuture.supplyAsync(
                () -> flowAs(SeedUsers.ANN).run("image/jpeg", ImageFixtures.jpeg(1500, 1000)));
        CompletableFuture<MediaFlow.Result> bob = CompletableFuture.supplyAsync(
                () -> flowAs(SeedUsers.BOB).run("image/jpeg", ImageFixtures.jpeg(900, 600)));

        MediaFlow.Result a = ann.join();
        MediaFlow.Result b = bob.join();

        assertThat(a.id()).isNotEqualTo(b.id());
        assertThat(ImageFixtures.decode(objectBytes("renditions/" + a.id() + "_1080.jpg")).getWidth()).isEqualTo(1080);
        assertThat(ImageFixtures.decode(objectBytes("renditions/" + b.id() + "_1080.jpg")).getWidth()).isEqualTo(900);
        assertThat(jdbc.queryForObject("SELECT owner_id FROM media WHERE id = ?", UUID.class, a.id()))
                .isEqualTo(SeedUsers.ANN.id());
        assertThat(jdbc.queryForObject("SELECT owner_id FROM media WHERE id = ?", UUID.class, b.id()))
                .isEqualTo(SeedUsers.BOB.id());
    }
}
