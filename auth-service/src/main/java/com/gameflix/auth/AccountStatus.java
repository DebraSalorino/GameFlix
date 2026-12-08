package com.gameflix.auth;

/**
 * Where an account is in its life: in use, waiting to be deleted (recoverable for 14 days), or
 * anonymized for good.
 *
 * <p>Where it sits: stored on {@link User} (column {@code status}, as text). Only ACTIVE accounts
 * can sign in or refresh.
 *
 * <p>Satisfies docs/SPEC-R2.md sections 4.1 and 4.6.
 */
public enum AccountStatus {
    ACTIVE,
    PENDING_DELETION,
    ANONYMIZED
}
