package com.instagram.users.dto;

import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /v1/users/me}. Omitted or null fields are left unchanged, an empty string clears the field.
 *
 * @param fullName new display name, max 100
 * @param bio new bio, max 150
 */
public record UpdateProfileRequest(@Size(max = 100) String fullName, @Size(max = 150) String bio) {
}
