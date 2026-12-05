package com.instagram.users.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /v1/auth/register}. Username and email are lowercased on construction,
 * so validation and storage always see the lowercase form.
 *
 * @param username 3-30 chars of {@code a-z 0-9 . _}
 * @param email valid email, max 255 chars
 * @param password 8-72 chars (72 is bcrypt's byte limit)
 */
public record RegisterRequest(
        @NotNull @Pattern(regexp = "^[a-z0-9._]{3,30}$", message = "must match ^[a-z0-9._]{3,30}$")
        String username,
        @NotNull @Email @Size(max = 255)
        String email,
        @NotNull @Size(min = 8, max = 72, message = "size must be between 8 and 72")
        String password) {

    public RegisterRequest {
        username = username == null ? null : username.toLowerCase();
        email = email == null ? null : email.toLowerCase();
    }
}
