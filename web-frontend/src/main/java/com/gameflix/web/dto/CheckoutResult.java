package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A started checkout, as {@code POST /api/v1/subscriptions/checkout} returns it (201).
 *
 * <p>Where it sits: {@code SubscriptionClient.checkout} → the browser is redirected to
 * {@code checkoutUrl}, the simulated payment page.
 *
 * <p>Satisfies docs/SPEC.md sections 7 and 8 (checkout; M-04).
 *
 * @param subscriptionId the PENDING subscription's id
 * @param status         "PENDING"
 * @param checkoutUrl    for example "/checkout/7/pay"
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CheckoutResult(Long subscriptionId, String status, String checkoutUrl) {
}
