package com.gameflix.web.dto;

import java.math.BigDecimal;

/**
 * What an upgrade costs now, from Subscription's {@code GET .../upgrade-quote}
 * (docs/SPEC-R2.md section 7.5).
 *
 * @param planId         the higher plan
 * @param planName       its name
 * @param proratedAmount the amount for the rest of the period
 * @param currency       the currency code
 */
public record UpgradeQuote(Long planId, String planName, BigDecimal proratedAmount, String currency) {
}
