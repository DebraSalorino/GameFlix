package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * The body of {@code POST /api/v1/users/me/deletion}: the password and the username typed again,
 * so an account is never deleted by accident (docs/SPEC-R2.md section 4.6).
 *
 * @param password        the account's current password
 * @param confirmUsername the username, typed by the user
 */
public record DeletionRequest(
        // @NotBlank: required, and not only spaces.
        @NotBlank String password,
        @NotBlank String confirmUsername) {
}
