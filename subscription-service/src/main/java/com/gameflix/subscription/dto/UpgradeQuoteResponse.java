package com.gameflix.subscription.dto;

import java.math.BigDecimal;

/**
 * Answer of {@code GET /api/v1/subscriptions/current/upgrade-quote}: what an upgrade costs now
 * for the rest of the period (docs/SPEC-R2.md section 7.5).
 *
 * @param planId         the higher plan
 * @param planName       its name
 * @param proratedAmount the price difference for the time left, rounded half-up to 2 decimals
 * @param currency       the subscription's currency
 */
public record UpgradeQuoteResponse(Long planId, String planName, BigDecimal proratedAmount, String currency) {
}
