package com.gameflix.catalog;

import org.springframework.http.HttpStatus;

/**
 * An administrator request broke a rule: a slug already in use (409), a license that ends before
 * it starts (400), a tier change in the past (400) or one already in effect (409).
 *
 * <p>Where it sits: thrown by {@link AdminGameService}; {@link GlobalExceptionHandler} answers with
 * the status and {@code {"message": ...}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 6.6.
 */
public class RequestRefusedException extends RuntimeException {

    private final HttpStatus status;

    /**
     * @param status  the HTTP status to answer with
     * @param message the message shown to the client
     */
    public RequestRefusedException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** @return the HTTP status to answer with */
    public HttpStatus getStatus() {
        return status;
    }
}
