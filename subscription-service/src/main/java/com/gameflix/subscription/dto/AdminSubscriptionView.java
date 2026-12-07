package com.gameflix.subscription.dto;

import java.util.List;

/**
 * Everything Subscription knows about one account, for the administrator's account page
 * (docs/SPEC-R2.md section 7.9). Read-only: payment state is shown, never changed here.
 *
 * @param subscription the current subscription, or null when there is none
 * @param invoices     the invoices, newest first
 * @param sessions     the active play sessions
 * @param overrides    the entitlement overrides, newest first
 */
public record AdminSubscriptionView(CurrentSubscriptionResponse subscription, List<InvoiceResponse> invoices,
                                    List<ActiveSessionResponse> sessions, List<OverrideResponse> overrides) {
}
