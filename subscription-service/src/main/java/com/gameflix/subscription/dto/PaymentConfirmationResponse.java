package com.gameflix.subscription.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The 200 body of a payment confirmation: {@code {"subscriptionId":7,"status":"ACTIVE"}} after
 * PAID, or {@code {"status":"DECLINED"}} after DECLINED.
 *
 * <p>Where it sits: built by {@code SubscriptionService.confirmPayment}.
 *
 * <p>Satisfies docs/SPEC.md section 7 (payment-confirmation 200 bodies).
 *
 * @param subscriptionId the subscription's id; null (and left out of the JSON) after DECLINED,
 *                       because the row has been deleted
 * @param status         "ACTIVE" or "DECLINED"
 */
// @JsonInclude(NON_NULL): leave a field out of the JSON when it is null.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record PaymentConfirmationResponse(Long subscriptionId, String status) {
}
