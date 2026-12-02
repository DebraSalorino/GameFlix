package com.gameflix.subscription.dto;

/**
 * An error body with one message, for example {@code {"message":"No active subscription"}}.
 *
 * <p>Where it sits: built only by {@code GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC.md section 4 ("Error bodies are {"message":"..."}. No stack traces or
 * exception messages in responses": the message is always one of our fixed strings).
 *
 * @param message a short, fixed, human-readable description of the problem
 */
public record ErrorResponse(String message) {
}
