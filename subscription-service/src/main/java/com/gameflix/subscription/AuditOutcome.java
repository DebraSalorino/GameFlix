package com.gameflix.subscription;

/**
 * Whether an audited action was carried out or refused.
 *
 * <p>Where it sits: passed to {@link AuditService#record} and stored in {@code audit_log.outcome}
 * as text (rule E-4).
 *
 * <p>Satisfies docs/SPEC-R2.md section 3.2 (outcome {@code SUCCESS} or {@code DENIED}).
 */
public enum AuditOutcome {
    SUCCESS,
    DENIED
}
