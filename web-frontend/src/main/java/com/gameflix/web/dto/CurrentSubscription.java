package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * The signed-in user's active subscription, as {@code GET /api/v1/subscriptions/current} returns it.
 *
 * <p>Where it sits: {@code SubscriptionClient.currentSubscription} → game and account pages.
 *
 * <p>Satisfies docs/SPEC.md sections 7 and 8 (game page by plan; account page; M-04).
 *
 * @param subscriptionId     the subscription's id
 * @param planName           the plan's name
 * @param tierRank           the plan's tier
 * @param status             ACTIVE
 * @param interval           MONTHLY or ANNUAL
 * @param currency           currency paid in
 * @param periodEnd          when the paid period ends
 * @param concurrentSessions sessions allowed at once
 * @param hasAccess          whether the subscription lets the user play now (run 15)
 * @param canceledAt         when it was canceled, or null
 * @param graceEndsAt        when a grace period ends, or null
 * @param paymentMethodStatus "OK" or "FAILING" (simulated)
 * @param pendingChange      a downgrade scheduled for the period end, or null (run 17)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CurrentSubscription(Long subscriptionId, String planName, int tierRank, String status,
                                  String interval, String currency, Instant periodEnd, int concurrentSessions,
                                  boolean hasAccess, Instant canceledAt, Instant graceEndsAt,
                                  String paymentMethodStatus, PendingChange pendingChange) {
}
