package com.instagram.posts.dto;

/**
 * Body of {@code PATCH /v1/posts/{postId}}. Caption is the only editable field today and it is mandatory; the
 * checks (null, max 2200 characters) live in the service so the error messages are specific.
 *
 * @param caption the new caption; empty and blank text are valid
 */
public record UpdatePostRequest(String caption) {
}
