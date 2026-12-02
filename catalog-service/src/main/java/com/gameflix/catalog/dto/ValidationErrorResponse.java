package com.gameflix.catalog.dto;

import java.util.Map;

/**
 * The 400 body for a request that broke a validation rule, for example
 * {@code {"message":"Invalid input","errors":{"tier":"must be less than or equal to 3"}}}.
 *
 * <p>Where it sits: built only by {@code GlobalExceptionHandler}.
 *
 * <p>Satisfies docs/SPEC.md section 4 ("Validation failures are 400 with
 * {"message":"Invalid input","errors":{"field":"reason"}}").
 *
 * @param message always "Invalid input"
 * @param errors  field name → what is wrong with that field
 */
public record ValidationErrorResponse(String message, Map<String, String> errors) {
}
