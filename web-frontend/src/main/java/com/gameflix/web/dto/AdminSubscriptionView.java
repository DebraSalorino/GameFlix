package com.gameflix.web.dto;

import java.util.List;

/**
 * Subscription's answer for one account ({@code GET /api/v1/admin/accounts/{userId}/subscription}).
 *
 * @param subscription the current subscription, or null
 * @param invoices     invoices, newest first
 * @param sessions     active play sessions
 * @param overrides    entitlement overrides, newest first
 */
public record AdminSubscriptionView(CurrentSubscription subscription, List<Invoice> invoices,
                                    List<ActiveSession> sessions, List<AccountOverride> overrides) {
}
