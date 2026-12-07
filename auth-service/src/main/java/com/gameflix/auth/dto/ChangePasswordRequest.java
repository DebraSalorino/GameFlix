package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * The JSON body of {@code PUT /api/v1/users/me/password}, for example
 * {@code {"currentPassword":"correct-horse-battery-1","newPassword":"new-horse-battery-22"}}.
 *
 * <p>Where it sits: Spring builds it; {@code @Valid} in {@code AccountSettingsController} checks
 * it (failure → 400 "Invalid input" with field errors).
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 (REQ-ACC-029, 031).
 *
 * @param currentPassword the password now in use (checked, never stored)
 * @param newPassword     12 to 64 characters, the same rule as registration
 */
public record ChangePasswordRequest(
        // @NotBlank: must be present and not just spaces.
        @NotBlank
        String currentPassword,

        // SECURITY: the same 12 to 64 limits as registration (bcrypt ignores bytes after 72).
        @NotBlank
        @Size(min = 12, max = 64)
        String newPassword) {
}
