package com.gameflix.web;

/**
 * Thrown when a sign-in or registration is over its rate limit.
 *
 * <p>Where it sits: {@link RateLimitInterceptor} → (exception) → {@link ServiceErrorHandler},
 * which shows the 429 page "Too many attempts. Try again in {n} minutes." The controller and the
 * Auth Service are never called.
 *
 * <p>Satisfies docs/SPEC-R2.md section 5 (REQ-SEC-007 to 009).
 */
public class TooManyAttemptsException extends RuntimeException {

    private final long minutes;

    /** @param minutes whole minutes until the next attempt is allowed */
    public TooManyAttemptsException(long minutes) {
        super("Too many attempts");
        this.minutes = minutes;
    }

    /** @return whole minutes until the next attempt is allowed */
    public long getMinutes() {
        return minutes;
    }
}
