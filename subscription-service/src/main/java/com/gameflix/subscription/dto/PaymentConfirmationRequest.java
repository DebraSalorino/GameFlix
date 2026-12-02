package com.gameflix.subscription.dto;

import com.gameflix.subscription.PaymentOutcome;
import jakarta.validation.constraints.NotNull;

/**
 * The JSON body of {@code POST /api/v1/subscriptions/{id}/payment-confirmation}:
 * {@code {"outcome":"PAID"}} or {@code {"outcome":"DECLINED"}}.
 *
 * <p>Where it sits: Spring builds it from the body and {@code @Valid} checks it; the controller
 * passes the outcome to {@code SubscriptionService.confirmPayment}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (the stand-in for the Stripe webhook; D-02, rule E-5).
 *
 * @param outcome PAID or DECLINED (any other text is a 400 "Invalid input")
 */
public record PaymentConfirmationRequest(
        @NotNull
        PaymentOutcome outcome) {
}
