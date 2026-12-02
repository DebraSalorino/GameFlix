package com.gameflix.subscription.dto;

import java.math.BigDecimal;

/**
 * One plan with its prices in the caller's currency, for example
 * {@code {"planId":2,"name":"Premium","tierRank":2,"monthlyPrice":14.99,"annualPrice":149.99,
 * "currency":"EUR","concurrentSessions":2}}.
 *
 * <p>Where it sits: built by {@code SubscriptionService.listPlans}; returned by
 * {@code GET /api/v1/plans}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (plans endpoint; M-04).
 *
 * @param planId             the plan's id
 * @param name               display name
 * @param tierRank           1, 2 or 3
 * @param monthlyPrice       price per month
 * @param annualPrice        price per year
 * @param currency           USD, EUR or GBP (from the token's region; USD without a token)
 * @param concurrentSessions sessions allowed at once
 */
public record PlanResponse(
        Long planId,
        String name,
        int tierRank,
        BigDecimal monthlyPrice,
        BigDecimal annualPrice,
        String currency,
        int concurrentSessions) {
}
