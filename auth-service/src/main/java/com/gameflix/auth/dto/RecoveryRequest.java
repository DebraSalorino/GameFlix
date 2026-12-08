package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * The body of {@code POST /api/v1/account-recovery} (docs/SPEC-R2.md section 4.6).
 *
 * @param username     the account's username
 * @param recoveryCode the code shown when the deletion was requested
 */
public record RecoveryRequest(
        // @NotBlank: required, and not only spaces.
        @NotBlank String username,
        @NotBlank String recoveryCode) {
}
