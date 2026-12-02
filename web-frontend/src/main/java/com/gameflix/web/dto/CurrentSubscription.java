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
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CurrentSubscription(Long subscriptionId, String planName, int tierRank, String status,
                                  String interval, String currency, Instant periodEnd, int concurrentSessions) {
}
