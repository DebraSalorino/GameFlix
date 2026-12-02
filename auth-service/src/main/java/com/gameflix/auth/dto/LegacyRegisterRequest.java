package com.gameflix.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The JSON body of the legacy {@code POST /register}, for example
 * {@code {"username":"debra_s","password":"correct-horse-battery"}}.
 *
 * <p>Where it sits: Spring builds it from the request body before
 * {@code LegacyAuthController.register} runs; {@code @Valid} there checks the rules below, and a
 * broken rule becomes 400 {@code {"message":"Invalid input","errors":{...}}}.
 *
 * <p>Satisfies docs/SPEC.md section 5, "Legacy endpoints" (M-02, SRS REQ-ACC-012 to 016): the same
 * username and password rules as the main registration.
 *
 * @param username 3 to 30 characters: letters, digits, underscore or hyphen, starting with a
 *                 letter or digit
 * @param password 12 to 64 characters; never trimmed or changed
 */
public record LegacyRegisterRequest(
        // @NotBlank: must be present and not just spaces. @Pattern: the same username rule as
        // RegisterRequest (see the explanation of the expression there).
        @NotBlank
        @Pattern(regexp = "^[A-Za-z0-9][A-Za-z0-9_-]{2,29}$")
        String username,

        // SECURITY: the same 12 to 64 limits as RegisterRequest (bcrypt ignores bytes after 72).
        @NotBlank
        @Size(min = 12, max = 64)
        String password) {
}
