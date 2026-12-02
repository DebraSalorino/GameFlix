package com.gameflix.subscription;

/**
 * The result of the simulated payment: the user pressed Pay or Decline.
 *
 * <p>Where it sits: sent in the body of {@code POST /api/v1/subscriptions/{id}/payment-confirmation}
 * and passed to {@link SubscriptionService#confirmPayment}. A future Stripe webhook would pass the
 * same values (rule E-5).
 *
 * <p>Satisfies docs/SPEC.md section 7 (outcome PAID or DECLINED; decision D-02).
 */
public enum PaymentOutcome {
    PAID,
    DECLINED
}
