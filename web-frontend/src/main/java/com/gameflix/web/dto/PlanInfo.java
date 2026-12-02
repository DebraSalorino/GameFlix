package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;

/**
 * One plan with prices, as Subscription's {@code GET /api/v1/plans} returns it.
 *
 * <p>Where it sits: {@code SubscriptionClient.listPlans} → the plans, checkout and game pages.
 *
 * <p>Satisfies docs/SPEC.md sections 7 and 8 (plans page; M-04).
 *
 * @param planId             the plan's id
 * @param name               display name
 * @param tierRank           1, 2 or 3
 * @param monthlyPrice       price per month
 * @param annualPrice        price per year
 * @param currency           USD, EUR or GBP
 * @param concurrentSessions sessions allowed at once
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PlanInfo(Long planId, String name, int tierRank, BigDecimal monthlyPrice,
                       BigDecimal annualPrice, String currency, int concurrentSessions) {
}
