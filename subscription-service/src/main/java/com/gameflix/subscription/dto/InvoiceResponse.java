package com.gameflix.subscription.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One invoice of {@code GET /api/v1/subscriptions/invoices} (docs/SPEC-R2.md section 7.2).
 *
 * @param invoiceId the invoice's id
 * @param kind      INITIAL, RENEWAL or UPGRADE
 * @param amount    the amount charged
 * @param currency  the currency code
 * @param outcome   PAID or FAILED
 * @param createdAt when it was charged
 */
public record InvoiceResponse(Long invoiceId, String kind, BigDecimal amount, String currency, String outcome,
                              Instant createdAt) {
}
