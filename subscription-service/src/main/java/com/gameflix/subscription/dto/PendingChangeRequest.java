package com.gameflix.subscription.dto;

import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code PUT /api/v1/subscriptions/current/pending-change}: the lower plan to switch to
 * at the end of the period (docs/SPEC-R2.md section 7.5).
 *
 * @param planId the lower plan
 */
public record PendingChangeRequest(
        // @NotNull: the field must be present (else 400 "Invalid input").
        @NotNull
        Long planId) {
}
