package com.instagram.posts.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /v1/posts}.
 *
 * @param mediaId a {@code READY} media item owned by the caller
 * @param caption optional text, max 2200 characters, stored as received
 */
public record CreatePostRequest(@NotNull UUID mediaId, @Size(max = 2200) String caption) {
}
