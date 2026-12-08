package com.gameflix.auth;

/**
 * Catalog or Subscription could not give its part of a data export, so no export is stored.
 *
 * <p>Where it sits: thrown by {@link CatalogClient#exportMyData} and
 * {@link SubscriptionClient#exportMyData}; {@link GlobalExceptionHandler} answers 503.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.6 ("503 if a service cannot be reached").
 */
public class ExportUnavailableException extends RuntimeException {

    /** @param cause the failed call */
    public ExportUnavailableException(Throwable cause) {
        super("A service could not give its part of a data export", cause);
    }
}
