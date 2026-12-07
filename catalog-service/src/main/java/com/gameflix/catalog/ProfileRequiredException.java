package com.gameflix.catalog;

/**
 * Thrown when a request needs a selected profile but the token has no {@code profileId}.
 *
 * <p>Where it sits: {@link FavoriteService} → (exception) → {@link GlobalExceptionHandler}, which
 * turns it into 409 {@code {"message":"Choose a profile first"}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.2 ("without one: 409").
 */
public class ProfileRequiredException extends RuntimeException {

    /** Creates the exception with a fixed message. */
    public ProfileRequiredException() {
        super("Choose a profile first");
    }
}
