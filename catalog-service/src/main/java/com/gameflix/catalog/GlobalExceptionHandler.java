package com.gameflix.catalog;

import com.gameflix.catalog.dto.ErrorResponse;
import com.gameflix.catalog.dto.ValidationErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns exceptions from controllers and services into the JSON error bodies of the spec.
 *
 * <p>Where it sits: when anything in controller → service → repository throws, Spring calls the
 * matching method here instead of sending its own error page. (A missing or bad token never
 * reaches here: Spring Security answers 401 or 403 before any controller runs.)
 *
 * <p>Satisfies docs/SPEC.md section 4 ("Error bodies are {"message":"..."}"; "Validation failures
 * are 400 with {"message":"Invalid input","errors":{...}}"; "No stack traces or exception messages
 * in responses"; "One GlobalExceptionHandler per service") and the 404 of section 6.
 */
// @RestControllerAdvice: these @ExceptionHandler methods apply to every controller, and their
// return values are written as JSON.
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * A query parameter broke a rule on {@code GameSearchParams} (for example {@code tier=7}), or
     * could not be turned into a number at all (for example {@code tier=abc}).
     *
     * @param ex the binding or validation failure, listing every broken field
     * @return 400 with {@code {"message":"Invalid input","errors":{field: problem}}}
     */
    // @ExceptionHandler: this method runs when the named exception type is thrown.
    // BindException also covers MethodArgumentNotValidException, which extends it.
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ValidationErrorResponse> handleValidation(BindException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            // SECURITY: a value that could not be converted (tier=abc) carries a long Spring
            // message naming Java types; replace it with a plain one.
            String problem = fieldError.getDefaultMessage();
            if (fieldError.isBindingFailure()) {
                problem = "invalid value";
            }
            // One message per field; keep the first if a field broke two rules.
            fieldErrors.putIfAbsent(fieldError.getField(), problem);
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ValidationErrorResponse("Invalid input", fieldErrors));
    }

    /**
     * A path variable could not be converted, for example {@code GET /api/v1/games/abc}.
     *
     * @param ex the conversion failure
     * @return 400 with {@code {"message":"Invalid input","errors":{"gameId":"invalid value"}}}
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ValidationErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        fieldErrors.put(ex.getName(), "invalid value");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ValidationErrorResponse("Invalid input", fieldErrors));
    }

    /**
     * No game has this id, or (for the public detail) the game is hidden.
     *
     * @param ex the not-found failure
     * @return 404 with {@code {"message":"Game not found"}}
     */
    @ExceptionHandler(GameNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleGameNotFound(GameNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Game not found"));
    }

    /**
     * An administrator request that broke a rule (docs/SPEC-R2.md section 6.6): 400, 404 or 409.
     *
     * @param ex the refusal, carrying its status and message
     * @return that status with {@code {"message": ...}}
     */
    @ExceptionHandler(RequestRefusedException.class)
    public ResponseEntity<ErrorResponse> handleRefused(RequestRefusedException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorResponse(ex.getMessage()));
    }

    /**
     * A favorites or history request without a selected profile (docs/SPEC-R2.md section 6.2).
     *
     * @param ex the refusal
     * @return 409 with {@code {"message":"Choose a profile first"}}
     */
    @ExceptionHandler(ProfileRequiredException.class)
    public ResponseEntity<ErrorResponse> handleProfileRequired(ProfileRequiredException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse("Choose a profile first"));
    }

    /**
     * Anything else. Spring's own web exceptions (unknown path → 404, wrong method → 405, ...)
     * keep their status; every other exception is a bug and becomes 500.
     *
     * @param ex the exception
     * @return the same status with a plain message, or 500 {@code {"message":"Something went wrong"}}
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleEverythingElse(Exception ex) {
        // Spring's web exceptions implement org.springframework.web.ErrorResponse and know their
        // own status code (the full name is used because our dto has the same simple name).
        if (ex instanceof org.springframework.web.ErrorResponse springError) {
            HttpStatusCode status = springError.getStatusCode();
            return ResponseEntity.status(status).body(new ErrorResponse("Request not supported"));
        }
        // SECURITY: the details go to the server log for the developer, never to the client.
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("Something went wrong"));
    }
}
