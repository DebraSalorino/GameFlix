package com.gameflix.subscription;

import com.gameflix.subscription.dto.DenialResponse;
import com.gameflix.subscription.dto.ErrorResponse;
import com.gameflix.subscription.dto.ValidationErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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
 * <p>Where it sits: when anything in controller → service → repository or {@link CatalogClient}
 * throws, Spring calls the matching method here. (A missing or bad token never reaches here:
 * Spring Security answers 401 or 403 first.)
 *
 * <p>Satisfies docs/SPEC.md section 4 (error bodies, validation 400, no stack traces, one handler
 * per service) and section 7 (403 {@code {"reasonCode","message"}}; 400, 403, 404, 409, 503).
 */
// @RestControllerAdvice: these @ExceptionHandler methods apply to every controller.
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * A request body broke a rule on its record (for example a missing {@code planId}).
     *
     * @param ex the validation failure (MethodArgumentNotValidException extends BindException)
     * @return 400 with {@code {"message":"Invalid input","errors":{field: problem}}}
     */
    // @ExceptionHandler: this method runs when the named exception type is thrown.
    @ExceptionHandler(BindException.class)
    public ResponseEntity<ValidationErrorResponse> handleValidation(BindException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ValidationErrorResponse("Invalid input", fieldErrors));
    }

    /**
     * The body could not be read: malformed JSON, or a value that is not one of an enum's names
     * (for example {@code "interval":"WEEKLY"} or {@code "outcome":"MAYBE"}).
     *
     * @param ex the parsing failure (its details are not returned)
     * @return 400 with {@code {"message":"Invalid input"}}
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        // SECURITY: a fixed message; the parser's own message can name internal classes.
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse("Invalid input"));
    }

    /**
     * A path variable could not be converted, for example {@code DELETE /api/v1/sessions/abc}.
     *
     * @param ex the conversion failure
     * @return 400 with {@code {"message":"Invalid input","errors":{"sessionId":"invalid value"}}}
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ValidationErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        fieldErrors.put(ex.getName(), "invalid value");
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ValidationErrorResponse("Invalid input", fieldErrors));
    }

    /**
     * A play request failed one of the five access conditions.
     *
     * @param ex the denial, with its reason code and message
     * @return 403 with {@code {"reasonCode":"...","message":"..."}}
     */
    @ExceptionHandler(PlayDeniedException.class)
    public ResponseEntity<DenialResponse> handlePlayDenied(PlayDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(new DenialResponse(ex.getReasonCode().name(), ex.getMessage()));
    }

    /**
     * Any other refusal a service decided on (404 plan, 409 active subscription, 503 Catalog down, ...).
     *
     * @param ex the refusal, with its status and fixed message
     * @return that status with {@code {"message":"..."}}
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> handleApiException(ApiException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorResponse(ex.getMessage()));
    }

    /**
     * Two changes to one subscription met at the same moment (optimistic locking, run 16 review):
     * the later one is refused so it cannot overwrite the earlier one.
     *
     * @param ex the refusal
     * @return 409 {@code {"message":"This subscription changed at the same moment. Please try again."}}
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleConcurrentChange(OptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("This subscription changed at the same moment. Please try again."));
    }

    /**
     * Anything else. Spring's own web exceptions (unknown path → 404, wrong method → 405, missing
     * header → 400, ...) keep their status; every other exception is a bug and becomes 500.
     *
     * @param ex the exception
     * @return the same status with a plain message, or 500 {@code {"message":"Something went wrong"}}
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleEverythingElse(Exception ex) {
        // Spring's web exceptions implement org.springframework.web.ErrorResponse and know their
        // status (the full name is used because our dto has the same simple name).
        if (ex instanceof org.springframework.web.ErrorResponse springError) {
            HttpStatusCode status = springError.getStatusCode();
            return ResponseEntity.status(status).body(new ErrorResponse("Request not supported"));
        }
        // SECURITY: the details go to the server log, never to the client.
        log.error("Unexpected error", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ErrorResponse("Something went wrong"));
    }
}
