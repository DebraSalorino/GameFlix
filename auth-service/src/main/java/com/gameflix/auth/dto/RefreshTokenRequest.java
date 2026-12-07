package com.gameflix.auth.dto;

/**
 * The JSON body of {@code POST /api/v1/auth/refresh} and {@code POST /api/v1/auth/logout}:
 * {@code {"refreshToken":"<43 characters>"}}.
 *
 * <p>Where it sits: Spring builds it from the body before {@code RefreshController} runs.
 *
 * <p>Satisfies docs/SPEC-R2.md section 4.3. It has no validation annotations on purpose: a missing
 * token must give the same 401 "Please sign in again" as a wrong one (refresh), or 204 (logout),
 * never a 400.
 *
 * @param refreshToken the refresh token from the sign-in or the last refresh; may be missing
 */
public record RefreshTokenRequest(String refreshToken) {
}
