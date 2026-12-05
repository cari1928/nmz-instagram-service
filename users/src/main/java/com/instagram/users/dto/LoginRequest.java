package com.instagram.users.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/**
 * Body of {@code POST /v1/auth/login}. The email is lowercased on construction.
 *
 * @param email the account email
 * @param password the plain password
 */
public record LoginRequest(@NotBlank @Email String email, @NotBlank String password) {

    public LoginRequest {
        email = email == null ? null : email.toLowerCase();
    }
}
