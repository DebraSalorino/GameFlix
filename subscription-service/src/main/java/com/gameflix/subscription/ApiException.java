package com.gameflix.subscription;

import org.springframework.http.HttpStatus;

/**
 * A request that cannot be completed, with the HTTP status and the fixed message to send back,
 * for example {@code new ApiException(HttpStatus.CONFLICT, "You already have an active subscription")}.
 *
 * <p>Where it sits: thrown by the services and by {@link CatalogClient}; caught by
 * {@link GlobalExceptionHandler}, which answers with that status and {@code {"message":"..."}}.
 * One class for every such error keeps the number of exception classes small.
 *
 * <p>Satisfies docs/SPEC.md section 4 (error bodies are {@code {"message":"..."}}) and the 400, 403,
 * 404, 409 and 503 cases of section 7. The message is always a fixed text written in this
 * service, never text from another exception.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    /**
     * @param status  the HTTP status to answer with
     * @param message the fixed message for the response body
     */
    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    /** @return the HTTP status to answer with */
    public HttpStatus getStatus() {
        return status;
    }
}
