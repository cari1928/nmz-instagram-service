package com.instagram.it;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.instagram.media.dto.CompleteUploadResponse;
import com.instagram.media.dto.CreateUploadResponse;

/**
 * Runs the three upload calls as one user: create, PUT to the pre-signed URL, complete.
 * Each step can also be called alone.
 */
public class MediaFlow {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    private final RestTestClient client;
    private final String token;

    public MediaFlow(RestTestClient client, String token) {
        this.client = client;
        this.token = token;
    }

    /**
     * Logs in a seed user through the login endpoint.
     *
     * @param client the test client
     * @param user the seed user
     * @return the access token
     */
    public static String login(RestTestClient client, SeedUsers.SeedUser user) {
        String body = "{\"email\":\"%s@example.com\",\"password\":\"%s\"}".formatted(user.username(), SeedUsers.PASSWORD);
        return client.post().uri("/v1/auth/login").contentType(MediaType.APPLICATION_JSON).body(body)
                .exchange().expectStatus().isOk()
                .expectBody(com.instagram.users.dto.LoginResponse.class).returnResult().getResponseBody()
                .accessToken();
    }

    /**
     * Requests an upload and expects {@code 201}.
     *
     * @param contentType declared content type
     * @param sizeBytes declared size
     * @return the created upload
     */
    public CreateUploadResponse create(String contentType, long sizeBytes) {
        return createRaw("{\"contentType\":\"%s\",\"sizeBytes\":%d}".formatted(contentType, sizeBytes))
                .expectStatus().isCreated()
                .expectBody(CreateUploadResponse.class).returnResult().getResponseBody();
    }

    /**
     * Sends a create request with a raw JSON body, for error cases.
     *
     * @param json the request body
     * @return the response spec to assert on
     */
    public RestTestClient.ResponseSpec createRaw(String json) {
        return client.post().uri("/v1/media/uploads").headers(h -> h.setBearerAuth(token))
                .contentType(MediaType.APPLICATION_JSON).body(json).exchange();
    }

    /**
     * PUTs bytes to a pre-signed URL with a plain HTTP client.
     *
     * @param uploadUrl the pre-signed URL
     * @param contentType the Content-Type header to send
     * @param bytes the body
     * @return the S3 response status code
     */
    public int put(String uploadUrl, String contentType, byte[] bytes) {
        try {
            return HTTP.send(HttpRequest.newBuilder(URI.create(uploadUrl)).header("Content-Type", contentType)
                    .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(),
                    HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (Exception e) {
            throw new IllegalStateException("PUT failed", e);
        }
    }

    /**
     * Calls complete and returns the response spec to assert on.
     *
     * @param uploadId the upload id (a string so malformed ids can be tested)
     * @return the response spec
     */
    public RestTestClient.ResponseSpec complete(String uploadId) {
        return client.post().uri("/v1/media/uploads/{id}/complete", uploadId)
                .headers(h -> h.setBearerAuth(token)).contentType(MediaType.APPLICATION_JSON).body("{}").exchange();
    }

    /**
     * Runs create, PUT and complete for the given file, expecting success.
     *
     * @param contentType content type of the file
     * @param bytes the file
     * @return the upload and the complete response
     */
    public Result run(String contentType, byte[] bytes) {
        CreateUploadResponse upload = create(contentType, bytes.length);
        put(upload.uploadUrl(), contentType, bytes);
        CompleteUploadResponse done = complete(upload.uploadId().toString()).expectStatus().isOk()
                .expectBody(CompleteUploadResponse.class).returnResult().getResponseBody();
        return new Result(upload, done);
    }

    /**
     * Outcome of a full flow.
     *
     * @param upload the create response
     * @param completed the complete response
     */
    public record Result(CreateUploadResponse upload, CompleteUploadResponse completed) {

        public UUID id() {
            return upload.uploadId();
        }
    }
}
