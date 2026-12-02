package com.gameflix.subscription.dto;

/**
 * The 201 body of a checkout, for example
 * {@code {"subscriptionId":7,"status":"PENDING","checkoutUrl":"/checkout/7/pay"}}.
 *
 * <p>Where it sits: built by {@code SubscriptionService.checkout}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (checkout 201; M-04).
 *
 * @param subscriptionId the new PENDING subscription's id
 * @param status         always "PENDING"
 * @param checkoutUrl    the frontend page where the simulated payment happens
 */
public record CheckoutResponse(Long subscriptionId, String status, String checkoutUrl) {
}
