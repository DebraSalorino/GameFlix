package com.gameflix.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

/**
 * An error body sent by one of the services, for example {@code {"message":"Invalid input",
 * "errors":{"password":"size must be between 12 and 64"}}} or
 * {@code {"reasonCode":"TIER_TOO_LOW","message":"..."}}.
 *
 * <p>Where it sits: a page controller reads it from a 4xx response to show the message next to
 * the right field (register) or on the page (login, checkout, play).
 *
 * <p>Satisfies docs/SPEC.md section 8 ("Field-level error text from the 400 body"; the play
 * denial message for each reason code).
 *
 * @param message    the service's message
 * @param reasonCode the play denial's reason code, or null for other errors
 * @param errors     field name → problem, or null when the error is not about fields
 */
// @JsonIgnoreProperties(ignoreUnknown = true): if a service adds a field later, ignore it instead
// of failing. The same annotation is on every record in this package.
@JsonIgnoreProperties(ignoreUnknown = true)
public record ApiError(String message, String reasonCode, Map<String, String> errors) {
}
