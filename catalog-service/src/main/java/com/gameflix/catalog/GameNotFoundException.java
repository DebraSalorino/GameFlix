package com.gameflix.catalog;

/**
 * Thrown when a game id does not exist, or (for the public detail endpoint) is not visible.
 *
 * <p>Where it sits: {@link GameService} → (exception) → {@link GlobalExceptionHandler}, which
 * turns it into 404 {@code {"message":"Game not found"}}.
 *
 * <p>Satisfies docs/SPEC.md section 6 (the 404 of {@code GET /api/v1/games/{gameId}} and of
 * {@code /access-rules}; "unknown id throws the not-found exception").
 */
public class GameNotFoundException extends RuntimeException {

    /** Creates the exception with a fixed message. */
    public GameNotFoundException() {
        super("Game not found");
    }
}
