package com.gameflix.subscription.dto;

import com.gameflix.subscription.BillingInterval;
import jakarta.validation.constraints.NotNull;

/**
 * The JSON body of {@code POST /api/v1/subscriptions/checkout}, for example
 * {@code {"planId":2,"interval":"MONTHLY","withdrawalAcknowledged":true}}.
 *
 * <p>Where it sits: Spring builds it from the body; {@code @Valid} checks the rules; then
 * {@code SubscriptionService.checkout} uses it.
 *
 * <p>Satisfies docs/SPEC.md section 7 (checkout body; M-04). A missing or false
 * {@code withdrawalAcknowledged} is not a validation error: the service answers it with its own
 * 400 message, "You must accept the withdrawal acknowledgement".
 *
 * @param planId                 the chosen plan's id
 * @param interval               MONTHLY or ANNUAL (any other text is a 400 "Invalid input")
 * @param withdrawalAcknowledged whether the acknowledgement box was ticked
 */
public record CheckoutRequest(
        // @NotNull: must be present.
        @NotNull
        Long planId,

        @NotNull
        BillingInterval interval,

        Boolean withdrawalAcknowledged) {
}
