package com.gameflix.auth;

/**
 * The Catalog Service could not delete a profile's library, so the profile is not deleted either.
 *
 * <p>Where it sits: {@link CatalogClient} → {@link ProfileService#delete} → (exception) →
 * {@link GlobalExceptionHandler}, which answers 503.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.4 (the 503 of {@code DELETE .../profiles/{profileId}}).
 */
public class CatalogUnavailableException extends RuntimeException {

    /** Creates the exception with a fixed message. */
    public CatalogUnavailableException() {
        super("Profiles cannot be deleted right now. Please try again later.");
    }

    /**
     * Creates the exception with a fixed message and the failure that caused it (for the log).
     *
     * @param cause what went wrong when calling Catalog
     */
    public CatalogUnavailableException(Throwable cause) {
        super("Profiles cannot be deleted right now. Please try again later.", cause);
    }
}
