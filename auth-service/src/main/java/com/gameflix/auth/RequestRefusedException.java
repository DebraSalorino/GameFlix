package com.gameflix.auth;

import org.springframework.http.HttpStatus;

/**
 * An administrator's request was refused: for example a search text that is too short (400) or an
 * account that does not exist (404).
 *
 * <p>Where it sits: thrown by {@link AdminAccountService}; {@link GlobalExceptionHandler} answers
 * with the status and {@code {"message": ...}}.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.7.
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
