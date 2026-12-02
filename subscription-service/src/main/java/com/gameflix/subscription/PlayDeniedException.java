package com.gameflix.subscription;

/**
 * A play request failed one of the five access conditions.
 *
 * <p>Where it sits: thrown by {@link EntitlementService#startSession}; caught by
 * {@link GlobalExceptionHandler}, which answers 403 {@code {"reasonCode","message"}}.
 *
 * <p>Satisfies docs/SPEC.md section 7, "Access decision" (M-05).
 */
public class PlayDeniedException extends RuntimeException {

    private final ReasonCode reasonCode;

    /**
     * @param reasonCode which condition failed
     * @param message    the user-facing message from the spec's table
     */
    public PlayDeniedException(ReasonCode reasonCode, String message) {
        super(message);
        this.reasonCode = reasonCode;
    }

    /** @return which condition failed */
    public ReasonCode getReasonCode() {
        return reasonCode;
    }
}
