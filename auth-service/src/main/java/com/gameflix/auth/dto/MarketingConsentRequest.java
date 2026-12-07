package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotNull;

/**
 * The JSON body of {@code PUT /api/v1/users/me/marketing-consent}: {@code {"granted":true}} or
 * {@code {"granted":false}}.
 *
 * <p>Where it sits: Spring builds it; {@code @Valid} in {@code AccountSettingsController} checks it.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.5 (REQ-DAT-016 to 018).
 *
 * @param granted true to agree to marketing, false to withdraw
 */
public record MarketingConsentRequest(
        // @NotNull: the answer must be given.
        @NotNull
        Boolean granted) {
}
