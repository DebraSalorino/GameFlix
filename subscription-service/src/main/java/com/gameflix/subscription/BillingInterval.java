package com.gameflix.subscription;

/**
 * How often a subscription is paid for: every month or every year.
 *
 * <p>Where it sits: sent in the checkout body as {@code "interval"} and stored on
 * {@link Subscription} (column {@code billing_interval}). It decides the period end when payment
 * is confirmed ({@link SubscriptionService#confirmPayment}).
 *
 * <p>Satisfies docs/SPEC.md section 7 (billing_interval MONTHLY, ANNUAL) and rule E-4 (stored as text).
 */
public enum BillingInterval {
    MONTHLY,
    ANNUAL
}
