package com.gameflix.subscription.dto;

import com.gameflix.subscription.PaymentOutcome;
import jakarta.validation.constraints.NotNull;

/**
 * Body of {@code POST /api/v1/subscriptions/current/payment-recovery}: the simulated result of
 * paying an overdue renewal (docs/SPEC-R2.md section 7.4).
 *
 * @param outcome PAID or DECLINED (missing or any other text is a 400 "Invalid input")
 */
public record PaymentRecoveryRequest(
        // @NotNull: the field must be present.
        @NotNull
        PaymentOutcome outcome) {
}
