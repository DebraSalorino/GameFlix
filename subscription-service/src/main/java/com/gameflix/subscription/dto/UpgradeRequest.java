package com.gameflix.subscription.dto;

import com.gameflix.subscription.PaymentOutcome;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/v1/subscriptions/current/upgrade} (docs/SPEC-R2.md section 7.5).
 *
 * @param planId  the higher plan
 * @param outcome the simulated payment result, PAID or DECLINED
 */
public record UpgradeRequest(
        // @NotNull: both fields must be present (else 400 "Invalid input").
        @NotNull
        Long planId,
        @NotNull
        PaymentOutcome outcome) {
}
