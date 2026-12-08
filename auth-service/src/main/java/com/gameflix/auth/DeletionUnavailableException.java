package com.gameflix.auth;

/**
 * Subscription or Catalog could not be reached while an account was being deleted, so nothing
 * changed (a deletion request) or the account is tried again later (anonymization).
 *
 * <p>Where it sits: thrown by {@link SubscriptionClient} and {@link CatalogClient};
 * {@link GlobalExceptionHandler} answers 503.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6.
 */
public class DeletionUnavailableException extends RuntimeException {

    /** @param cause the failed call */
    public DeletionUnavailableException(Throwable cause) {
        super("A service could not be reached during an account deletion", cause);
    }
}
