package com.gameflix.auth;

/**
 * Thrown when a password change gives the wrong current password.
 *
 * <p>Where it sits: {@link AccountSettingsService#changePassword} → (exception) →
 * {@link GlobalExceptionHandler}, which answers 400 {@code {"message":"Current password is incorrect"}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3 (REQ-ACC-029).
 */
public class CurrentPasswordIncorrectException extends RuntimeException {

    /** Creates the exception with the fixed message. */
    public CurrentPasswordIncorrectException() {
        super("Current password is incorrect");
    }
}
