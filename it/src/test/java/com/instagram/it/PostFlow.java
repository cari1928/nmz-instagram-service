package com.instagram.it;

import java.util.UUID;

import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.client.RestTestClient.ResponseSpec;

import com.jayway.jsonpath.JsonPath;

/** Post calls as one user: get a {@code READY} media item, create a post, read a post. */
public class PostFlow {

    private final RestTestClient client;
    private final AuthHelper auth;
    private final SeedUsers.SeedUser user;
    private final String token;

    public PostFlow(RestTestClient client, AuthHelper auth, SeedUsers.SeedUser user) {
        this.client = client;
        this.auth = auth;
        this.user = user;
        this.token = auth.login(user);
    }

    /**
     * Uploads a 2000x1500 JPEG through the media flow.
     *
     * @return the id of a {@code READY} media item owned by this user
     */
    public UUID readyMedia() {
        return new MediaFlow(client, token).run("image/jpeg", ImageFixtures.jpeg(2000, 1500)).id();
    }

    /**
     * Requests an upload but never sends the bytes, so the media stays {@code UPLOADING}.
     *
     * @return the id of an {@code UPLOADING} media item
     */
    public UUID uploadingMedia() {
        return new MediaFlow(client, token).create("image/jpeg", 1000).uploadId();
    }

    /**
     * Sends {@code POST /v1/posts} with a typed body.
     *
     * @param idempotencyKey the header value, or null to omit it
     * @param mediaId the media id
     * @param caption the caption, or null to omit it
     * @return the response spec
     */
    public ResponseSpec create(String idempotencyKey, UUID mediaId, String caption) {
        String json = caption == null ? "{\"mediaId\":\"%s\"}".formatted(mediaId)
                : "{\"mediaId\":\"%s\",\"caption\":\"%s\"}".formatted(mediaId, caption);
        return createRaw(idempotencyKey, json);
    }

    /**
     * Sends {@code POST /v1/posts} with a raw body.
     *
     * @param idempotencyKey the header value, or null to omit it
     * @param json the request body
     * @return the response spec
     */
    public ResponseSpec createRaw(String idempotencyKey, String json) {
        return client.post().uri("/v1/posts").headers(h -> {
            h.setBearerAuth(token);
            if (idempotencyKey != null) {
                h.set("Idempotency-Key", idempotencyKey);
            }
        }).contentType(MediaType.APPLICATION_JSON).body(json).exchange();
    }

    /**
     * Creates a post with a fresh key and expects {@code 201}.
     *
     * @param mediaId the media id
     * @param caption the caption, or null
     * @return the new post id
     */
    public UUID createOk(UUID mediaId, String caption) {
        String body = create(UUID.randomUUID().toString(), mediaId, caption).expectStatus().isCreated()
                .returnResult(String.class).getResponseBody();
        return UUID.fromString(JsonPath.read(body, "$.postId"));
    }

    /**
     * Uploads a media item and creates a post from it.
     *
     * @param caption the caption, or null
     * @return the new post id
     */
    public UUID newPost(String caption) {
        return createOk(readyMedia(), caption);
    }

    /**
     * Reads a post.
     *
     * @param postId the post id (a string so malformed ids can be tested)
     * @return the response spec
     */
    public ResponseSpec read(String postId) {
        return auth.get("/v1/posts/" + postId, token);
    }

    /**
     * Sends {@code PATCH /v1/posts/{postId}} as this user with a raw body.
     *
     * @param postId the post id (a string so malformed ids can be tested)
     * @param rawJson the request body
     * @return the response spec
     */
    public ResponseSpec updateCaption(String postId, String rawJson) {
        return auth.patch("/v1/posts/" + postId, rawJson, token);
    }

    /**
     * Sends {@code PATCH /v1/posts/{postId}} as this user with no body at all.
     *
     * @param postId the post id
     * @return the response spec
     */
    public ResponseSpec updateCaptionWithoutBody(String postId) {
        return client.patch().uri("/v1/posts/" + postId).headers(h -> h.setBearerAuth(token)).exchange();
    }

    /**
     * Lists a user's posts.
     *
     * @param userId the author
     * @param query the query string without the leading {@code ?}, may be empty
     * @return the response spec
     */
    public ResponseSpec list(String userId, String query) {
        return auth.get("/v1/users/" + userId + "/posts" + (query.isEmpty() ? "" : "?" + query), token);
    }

    public SeedUsers.SeedUser user() {
        return user;
    }
}
