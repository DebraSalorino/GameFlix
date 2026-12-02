package com.gameflix.auth.dto;

/**
 * A success body with one message, for example {@code {"message":"Login successful"}}.
 *
 * <p>Where it sits: returned by {@code LegacyAuthController} for its two 200 responses. Error
 * bodies use {@link ErrorResponse}, which has the same shape; a separate record keeps "success"
 * and "error" apart when reading the code.
 *
 * <p>Satisfies docs/SPEC.md section 5, "Legacy endpoints" (M-02): the exact course response bodies.
 *
 * @param message the fixed text the course contract requires
 */
public record MessageResponse(String message) {
}
