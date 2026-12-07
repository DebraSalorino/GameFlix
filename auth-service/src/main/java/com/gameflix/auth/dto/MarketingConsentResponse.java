package com.gameflix.auth.dto;

import java.time.Instant;

/**
 * The answer of {@code PUT /api/v1/users/me/marketing-consent}, for example
 * {@code {"granted":true,"changedAt":"2026-12-07T12:00:00Z","policyVersion":"2026-12"}}.
 *
 * <p>Where it sits: built by {@code AccountSettingsService.setMarketingConsent}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.5.
 *
 * @param granted       whether the user now agrees to marketing
 * @param changedAt     when this change happened (the agreement or the withdrawal)
 * @param policyVersion the consent wording in force ("2026-12")
 */
public record MarketingConsentResponse(boolean granted, Instant changedAt, String policyVersion) {
}
