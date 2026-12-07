package com.gameflix.subscription;

/**
 * The life cycle of a subscription: PENDING after checkout, ACTIVE after payment.
 *
 * <p>Where it sits: stored on {@link Subscription} (column {@code status}). EXPIRED exists in the
 * table design but nothing sets it yet: an ACTIVE subscription whose period end has passed is
 * simply not counted (see docs/KNOWN_LIMITATIONS.md, renewal).
 *
 * <p>Satisfies docs/SPEC.md section 7 (status PENDING, ACTIVE, EXPIRED; REQ-SUB-015 PENDING
 * becomes ACTIVE) and rule E-4 (stored as text, so new statuses need no schema change).
 */
public enum SubscriptionStatus {
    PENDING,
    ACTIVE,
    // Payment failed at renewal; access continues for 7 days (run 16).
    GRACE,
    // Grace ended without payment; no access until the user pays.
    PAST_DUE,
    // The user canceled; access continues until period_end, then EXPIRED (run 16).
    CANCELED,
    EXPIRED
}
