package com.gameflix.auth;

import com.gameflix.auth.dto.ErrorResponse;
import com.gameflix.auth.dto.ValidationErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns exceptions thrown by controllers and services into clean JSON error responses.
 *
 * <p>Where it sits: when anything in controller → service → repository throws one of the
 * exceptions below, Spring calls the matching method here instead of returning a 500.
 * (401s for bad tokens never reach here; Spring Security sends those before any controller runs.)
 *
 * <p>Satisfies SPEC.md section 4 ("Error handling") and section 3 (409 chosen by constraint name),
 * plus the assignment requirements for the 400, 401 and 409 status codes. The final build adds
 * the legacy wording for {@code POST /register} and {@code POST /login} (docs/SPEC.md section 5,
 * M-02): the message is chosen by which endpoint was called.
 */
// @RestControllerAdvice: the @ExceptionHandler methods in this class apply to every controller,
// and their return values are written as JSON.
@RestControllerAdvice
public class GlobalExceptionHandler {

    // The two legacy paths (LegacyAuthController). Their errors use the course's own wording.
    private static final String LEGACY_REGISTER_PATH = "/register";
    private static final String LEGACY_LOGIN_PATH = "/login";

    // The refresh-token endpoints (RefreshController), whose bad bodies are not a 400.
    private static final String REFRESH_PATH = "/api/v1/auth/refresh";
    private static final String LOGOUT_PATH = "/api/v1/auth/logout";

    /**
     * A request body broke a validation rule (for example, an 11-character password).
     *
     * @param ex the validation failure, listing every broken rule
     * @return 400 with {@code {"message":"Invalid input","errors":{field: problem}}}
     */
    // @ExceptionHandler: this method runs when the named exception type is thrown.
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ValidationErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        // LinkedHashMap keeps the errors in the order they were found.
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fieldError : ex.getBindingResult().getFieldErrors()) {
            // One message per field keeps the body simple; keep the first if a field broke two rules.
            fieldErrors.putIfAbsent(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(new ValidationErrorResponse("Invalid input", fieldErrors));
    }

    /**
     * The body could not be read: malformed JSON, the wrong JSON type, or no body at all.
     *
     * @param ex      the parsing failure (its details are deliberately not returned)
     * @param request the HTTP request, used to tell the refresh endpoints apart
     * @return 400 with {@code {"message":"Invalid input"}}; for {@code /api/v1/auth/refresh} 401
     *         "Please sign in again", for {@code /api/v1/auth/logout} 204
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex,
                                                              HttpServletRequest request) {
        // The refresh endpoints keep their own contract for any bad body (docs/SPEC-R2.md 4.3):
        // refresh answers "Please sign in again", logout always succeeds.
        if (REFRESH_PATH.equals(request.getRequestURI())) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse("Please sign in again"));
        }
        if (LOGOUT_PATH.equals(request.getRequestURI())) {
            return ResponseEntity.noContent().build();
        }
        // SECURITY: a fixed message only; the parser's own message can expose internal class names.
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse("Invalid input"));
    }

    /**
     * The database refused an insert because a unique constraint was broken.
     *
     * @param ex      the database error; its root cause names the violated constraint
     * @param request the HTTP request, used to tell the legacy {@code POST /register} apart
     * @return 409 with "Email already registered", "Username already taken" or "Already registered";
     *         for the legacy {@code POST /register}, "Username already exists"
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDuplicate(DataIntegrityViolationException ex,
                                                         HttpServletRequest request) {
        // Exceptions get wrapped as they travel up: MySQL's error is wrapped by Hibernate's,
        // which is wrapped by Spring's. getMostSpecificCause() unwraps to the innermost one,
        // MySQL's own error, whose message looks like:
        //   Duplicate entry 'debra@example.com' for key 'users.uk_users_email'
        // We look only for the constraint name in it and never send the message itself,
        // because it contains the submitted value and internal table names.
        String databaseMessage = ex.getMostSpecificCause().getMessage();
        if (databaseMessage == null) {
            databaseMessage = "";
        }

        String clientMessage = "Already registered";
        boolean legacyRegister = LEGACY_REGISTER_PATH.equals(request.getRequestURI());
        if (legacyRegister && databaseMessage.contains("uk_users_username")) {
            // The legacy contract's exact wording (docs/SPEC.md section 5).
            clientMessage = "Username already exists";
        } else if (databaseMessage.contains("uk_users_email")) {
            clientMessage = "Email already registered";
        } else if (databaseMessage.contains("uk_users_username")) {
            clientMessage = "Username already taken";
        }

        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(clientMessage));
    }

    /**
     * The email was unknown or the password was wrong.
     *
     * @param ex      the login failure (which of the two is deliberately not recorded)
     * @param request the HTTP request, used to tell the legacy {@code POST /login} apart
     * @return 401 with {@code {"message":"Invalid email or password"}}, or for the legacy
     *         {@code POST /login}, {@code {"message":"Invalid username or password"}}
     */
    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCredentials(InvalidCredentialsException ex,
                                                                  HttpServletRequest request) {
        // SECURITY: one generic message for every failure, so nobody can probe which accounts exist.
        String clientMessage = "Invalid email or password";
        if (LEGACY_LOGIN_PATH.equals(request.getRequestURI())) {
            // The legacy contract logs in by username, so its wording names the username.
            clientMessage = "Invalid username or password";
        }
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse(clientMessage));
    }

    /**
     * A refresh token could not be used: unknown, expired, revoked or already used
     * (docs/SPEC-R2.md section 4.3).
     *
     * @param ex the refusal (which reason is deliberately not told)
     * @return 401 with {@code {"message":"Please sign in again"}}
     */
    @ExceptionHandler(RefreshRejectedException.class)
    public ResponseEntity<ErrorResponse> handleRefreshRejected(RefreshRejectedException ex) {
        // SECURITY: one message for every reason, so nobody can probe which tokens exist.
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ErrorResponse("Please sign in again"));
    }

    /**
     * A password change gave the wrong current password (docs/SPEC-R2.md section 4.3).
     *
     * @param ex the refusal
     * @return 400 with {@code {"message":"Current password is incorrect"}}
     */
    @ExceptionHandler(CurrentPasswordIncorrectException.class)
    public ResponseEntity<ErrorResponse> handleCurrentPasswordIncorrect(CurrentPasswordIncorrectException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(new ErrorResponse("Current password is incorrect"));
    }

    /**
     * Two changes to one account met at the same moment (for example an administrator's unlock and
     * a failed sign-in): the later one is refused instead of overwriting the earlier (run 21 review).
     *
     * @param ex the refusal
     * @return 409 {@code {"message":"This account changed at the same moment. Please try again."}}
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleConcurrentChange(OptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("This account changed at the same moment. Please try again."));
    }

    /**
     * An administrator's request was refused (docs/SPEC-R2.md section 4.7): 400 or 404.
     *
     * @param ex the refusal, carrying its status and message
     * @return that status with {@code {"message": ...}}
     */
    @ExceptionHandler(RequestRefusedException.class)
    public ResponseEntity<ErrorResponse> handleRefused(RequestRefusedException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorResponse(ex.getMessage()));
    }

    /**
     * A profile rule was broken (docs/SPEC-R2.md section 4.4): 400, 403, 404 or 409.
     *
     * @param ex the refusal, carrying its status and message
     * @return that status with {@code {"message": ...}}
     */
    @ExceptionHandler(ProfileException.class)
    public ResponseEntity<ErrorResponse> handleProfile(ProfileException ex) {
        return ResponseEntity.status(ex.getStatus()).body(new ErrorResponse(ex.getMessage()));
    }

    /**
     * Subscription could not be reached during a deletion request; nothing changed (SPEC-R2 4.6).
     *
     * @param ex the failure
     * @return 503 with {@code {"message":"Your account cannot be deleted right now. Please try again later."}}
     */
    @ExceptionHandler(DeletionUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleDeletionUnavailable(DeletionUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorResponse("Your account cannot be deleted right now. Please try again later."));
    }

    /**
     * Catalog or Subscription could not give its part of a data export (docs/SPEC-R2.md 4.6).
     *
     * @param ex the failure
     * @return 503 with {@code {"message":"Your data cannot be collected right now. Please try again later."}}
     */
    @ExceptionHandler(ExportUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleExportUnavailable(ExportUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ErrorResponse("Your data cannot be collected right now. Please try again later."));
    }

    /**
     * Catalog could not delete a profile's library, so the profile was kept (docs/SPEC-R2.md 4.4).
     *
     * @param ex the failure
     * @return 503 with {@code {"message":"Profiles cannot be deleted right now. Please try again later."}}
     */
    @ExceptionHandler(CatalogUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleCatalogUnavailable(CatalogUnavailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ErrorResponse(ex.getMessage()));
    }
}
