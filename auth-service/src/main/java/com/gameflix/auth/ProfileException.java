package com.gameflix.auth;

import org.springframework.http.HttpStatus;

/**
 * A profile request broke one of the rules: another user's account (403), a bad name or avatar
 * (400), an unknown profile (404), a sixth or the last profile (409).
 *
 * <p>Where it sits: thrown by {@link ProfileService}; {@link GlobalExceptionHandler} answers with
 * the status and {@code {"message": ...}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.4.
 */
public class ProfileException extends RuntimeException {

    private final HttpStatus status;

    /**
     * @param status  the HTTP status to answer with
     * @param message the message shown to the client
     */
    public ProfileException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** @return the HTTP status to answer with */
    public HttpStatus getStatus() {
        return status;
    }
}
