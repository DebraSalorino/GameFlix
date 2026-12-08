package com.gameflix.subscription.dto;

import java.util.List;

/**
 * Subscription's part of a user's data export: {@code GET /api/v1/me/export} (docs/SPEC-R2.md 4.6).
 *
 * @param subscriptions every subscription, newest first
 * @param invoices      every invoice, newest first
 * @param sessions      every play session, newest first
 */
public record SubscriptionExportResponse(List<ExportSubscription> subscriptions, List<InvoiceResponse> invoices,
                                         List<ExportSession> sessions) {
}
