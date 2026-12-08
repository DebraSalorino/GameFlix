package com.gameflix.subscription.dto;

import java.time.Instant;

/**
 * One subscription in the data export (docs/SPEC-R2.md section 4.6), in any state.
 *
 * @param subscriptionId  its id
 * @param planName        the plan's name
 * @param billingInterval MONTHLY or ANNUAL
 * @param status          its state
 * @param currency        the currency paid in
 * @param createdAt       when it was bought
 * @param periodEnd       the end of its current or last period
 * @param canceledAt      when it was canceled, or null
 */
public record ExportSubscription(Long subscriptionId, String planName, String billingInterval, String status,
                                 String currency, Instant createdAt, Instant periodEnd, Instant canceledAt) {
}
