package com.instagram.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.instagram.media.dto.CreateUploadResponse;
import com.instagram.media.service.helpers.MediaUrlBuilder;

/** Happy path of the upload flow against the real app, Postgres and LocalStack. */
class MediaUploadIT extends AbstractMediaIT {

    private static final String JPEG = "image/jpeg";
    private static final String PNG = "image/png";

    @Autowired
    private MediaUrlBuilder urls;

    @Test
    void createUploadStoresAnUploadingRowAndReturnsAPresignedUrl() {
        byte[] jpeg = ImageFixtures.jpeg(2000, 1500);

        CreateUploadResponse upload = flowAs(SeedUsers.ANN).create(JPEG, jpeg.length);

        assertThat(upload.uploadUrl()).isNotBlank();
        assertThat(upload.expiresAt()).isBetween(Instant.now().plus(Duration.ofMinutes(14)),
                Instant.now().plus(Duration.ofMinutes(16)));
        Map<String, Object> row = jdbc.queryForMap("SELECT * FROM media WHERE id = ?", upload.uploadId());
        assertThat(row).containsEntry("status", "UPLOADING")
                .containsEntry("owner_id", SeedUsers.ANN.id())
                .containsEntry("s3_key", "originals/" + upload.uploadId() + ".jpg")
                .containsEntry("content_type", JPEG);
    }

    @Test
    void fullFlowProducesA1080WideRendition() throws Exception {
        byte[] jpeg = ImageFixtures.jpeg(2000, 1500);
        MediaFlow flow = flowAs(SeedUsers.ANN);

        CreateUploadResponse upload = flow.create(JPEG, jpeg.length);
        assertThat(flow.put(upload.uploadUrl(), JPEG, jpeg)).isEqualTo(200);
        String originalKey = "originals/" + upload.uploadId() + ".jpg";
        assertThat(objectBytes(originalKey)).isEqualTo(jpeg);

        var done = flow.complete(upload.uploadId().toString()).expectStatus().isOk()
                .expectBody(com.instagram.media.dto.CompleteUploadResponse.class).returnResult().getResponseBody();
        assertThat(done.mediaId()).isEqualTo(upload.uploadId());
        assertThat(done.status().name()).isEqualTo("READY");

        String key = "renditions/" + upload.uploadId() + "_1080.jpg";
        byte[] rendition = objectBytes(key);
        assertThat(rendition[0]).isEqualTo((byte) 0xFF);
        assertThat(rendition[1]).isEqualTo((byte) 0xD8);
        BufferedImage image = ImageFixtures.decode(rendition);
        assertThat(image.getWidth()).isEqualTo(1080);
        assertThat(image.getHeight()).isEqualTo(810);

        assertThat(statusOf(upload.uploadId())).isEqualTo("READY");
        String renditions = jdbc.queryForObject("SELECT renditions::text FROM media WHERE id = ?", String.class,
                upload.uploadId());
        assertThat(renditions).contains("\"1080\"").contains(key);

        HttpResponse<byte[]> download = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(urls.url(key))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(rendition);
    }

    @Test
    void transparentPngIsFlattenedOntoWhite() {
        byte[] png = ImageFixtures.pngWithTransparentLeftHalf(1500, 1000);

        MediaFlow.Result result = flowAs(SeedUsers.ANN).run(PNG, png);

        BufferedImage image = ImageFixtures.decode(objectBytes(renditionKey(result.id())));
        assertThat(image.getColorModel().hasAlpha()).isFalse();
        assertThat(image.getWidth()).isEqualTo(1080);
        Color transparentArea = new Color(image.getRGB(100, 100));
        assertThat(transparentArea.getRed()).isGreaterThan(245);
        assertThat(transparentArea.getGreen()).isGreaterThan(245);
        assertThat(transparentArea.getBlue()).isGreaterThan(245);
        Color opaqueArea = new Color(image.getRGB(900, 500));
        assertThat(opaqueArea.getBlue()).isGreaterThan(200);
        assertThat(opaqueArea.getRed()).isLessThan(60);
    }

    @Test
    void smallImagesAreNotUpscaled() {
        MediaFlow.Result result = flowAs(SeedUsers.ANN).run(JPEG, ImageFixtures.jpeg(600, 400));

        BufferedImage image = ImageFixtures.decode(objectBytes(renditionKey(result.id())));
        assertThat(image.getWidth()).isEqualTo(600);
        assertThat(image.getHeight()).isEqualTo(400);
    }

    private static String renditionKey(UUID id) {
        return "renditions/" + id + "_1080.jpg";
    }
}
