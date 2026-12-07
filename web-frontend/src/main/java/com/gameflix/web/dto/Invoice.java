package com.gameflix.web.dto;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One invoice from Subscription's {@code GET /api/v1/subscriptions/invoices}, for the account
 * page's billing history (docs/SPEC-R2.md sections 7.2 and 8.2).
 *
 * @param invoiceId the invoice's id
 * @param kind      INITIAL, RENEWAL or UPGRADE
 * @param amount    the amount charged
 * @param currency  the currency code
 * @param outcome   PAID or FAILED
 * @param createdAt when it was charged
 */
public record Invoice(Long invoiceId, String kind, BigDecimal amount, String currency, String outcome,
                      Instant createdAt) {
}
