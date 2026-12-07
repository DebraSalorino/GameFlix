package com.gameflix.subscription.dto;

/**
 * Body of {@code PUT /api/v1/subscriptions/current/simulated-payment-method}: whether the next
 * (simulated) renewal payment works (docs/SPEC-R2.md section 7.4; D-68).
 *
 * @param status "OK" or "FAILING" (checked in SubscriptionService; anything else is 400)
 */
public record SimulatedPaymentMethodRequest(String status) {
}
