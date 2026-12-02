package com.gameflix.auth.dto;

/**
 * The JSON body of the legacy {@code POST /login}, for example
 * {@code {"username":"debra_s","password":"correct-horse-battery"}}.
 *
 * <p>Where it sits: Spring builds it from the request body before
 * {@code LegacyAuthController.login} runs, then {@code AuthService.legacyLogin} checks it.
 *
 * <p>Satisfies docs/SPEC.md section 5, "Legacy endpoints" (M-02): any body that is not a matching
 * username and password is answered with 401, so this record deliberately has no validation
 * annotations (a 400 for a missing field would break that contract).
 *
 * @param username the username to look up; may be missing
 * @param password the plaintext password to check; may be missing
 */
public record LegacyLoginRequest(String username, String password) {
}
