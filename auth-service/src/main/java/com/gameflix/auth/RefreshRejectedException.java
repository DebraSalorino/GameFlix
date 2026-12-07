package com.gameflix.auth;

/**
 * Thrown when a refresh token cannot be used: unknown, expired, revoked, or already used.
 *
 * <p>Where it sits: {@link RefreshTokenService#consume} → (exception) →
 * {@link GlobalExceptionHandler}, which answers 401 {@code {"message":"Please sign in again"}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 ("401 Please sign in again for anything else").
 * SECURITY: one exception for every reason, so the caller learns nothing about which one it was.
 */
public class RefreshRejectedException extends RuntimeException {

    /** Creates the exception with a fixed message (never sent as is; the handler writes its own). */
    public RefreshRejectedException() {
        super("Please sign in again");
    }
}
