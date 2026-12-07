package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * The caller's active subscription, returned by {@code GET /api/v1/subscriptions/current}, for
 * example {@code {"subscriptionId":7,"planName":"Premium","tierRank":2,"status":"ACTIVE",
 * "interval":"MONTHLY","currency":"EUR","periodEnd":"2027-01-02T19:00:00Z","concurrentSessions":2}}.
 *
 * <p>Where it sits: built by {@code SubscriptionService.getCurrentSubscription}; the frontend
 * uses it for the game page and the account page.
 *
 * <p>Satisfies docs/SPEC.md section 7 (current subscription 200 body; M-04).
 *
 * @param subscriptionId     the subscription's id
 * @param planName           the plan's name
 * @param tierRank           the plan's tier
 * @param status             ACTIVE, GRACE, PAST_DUE or CANCELED
 * @param interval           MONTHLY or ANNUAL
 * @param currency           the currency paid in
 * @param periodEnd          when the paid period ends
 * @param concurrentSessions sessions allowed at once
 * @param hasAccess          whether the subscription lets the user play now (rule E-3)
 * @param canceledAt         when it was canceled, or null
 * @param graceEndsAt        when a grace period ends (start + 7 days), or null
 * @param paymentMethodStatus "OK" or "FAILING" (simulated)
 * @param pendingChange      a plan change at period end, or null (run 17)
 */
public record CurrentSubscriptionResponse(
        Long subscriptionId,
        String planName,
        int tierRank,
        String status,
        String interval,
        String currency,
        Instant periodEnd,
        int concurrentSessions,
        boolean hasAccess,
        Instant canceledAt,
        Instant graceEndsAt,
        String paymentMethodStatus,
        PendingChangeResponse pendingChange) {
}
